package io.github.jojo534765.autobuilder.builder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.data.SchematicHolder;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import io.github.jojo534765.autobuilder.gui.AutoBuilderScreen;
import io.github.jojo534765.autobuilder.mixin.ClientInputAccessor;
import io.github.jojo534765.autobuilder.navigation.LocalNavigator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class BuilderEngine {
    private static final long MAX_SCAN_BLOCKS = 500_000L;
    private static final int SCHEMATIC_WARMUP_TICKS = 45;
    private static final double INTERACTION_RANGE = 4.35;
    private static final int MAX_PLACE_RETRIES = 3;
    private static final int MAX_STUCK_TICKS = 45;

    private enum Phase {
        IDLE, PREPARING, CLEARING, BUILDING
    }

    private enum NavigationResult {
        REACHED, MOVING, FAILED
    }

    private LitematicaSchematic schematic;
    private Path loadedFile;
    private BlockPos baseOrigin;
    private final List<SchematicPlacement> previewPlacements = new ArrayList<>();
    private int repeatCount = 1;

    private final List<BlockPos> clearQueue = new ArrayList<>();
    private final List<BlockPos> buildQueue = new ArrayList<>();
    private final Map<Block, Integer> requiredMaterials = new HashMap<>();
    private int cursor;
    private int warmupTicks;
    private int cleared;
    private int placed;
    private int missingMaterial;
    private int pulledFromInventory;
    private int blocked;
    private int skipped;
    private boolean running;
    private Phase phase = Phase.IDLE;
    private String status = "Noch keine Litematica geladen.";

    // A temporary inventory swap is restored on material change or stop.
    private int temporaryInventorySlot = -1;
    private int temporaryHotbarSlot = -1;
    private Block temporaryBlock;
    private int originalSelectedSlot = -1;
    private int lastAutoSelectedSlot = -1;

    // Navigator and interaction state.
    private BlockPos navigationTarget;
    private List<BlockPos> navigationPath = List.of();
    private int navigationIndex;
    private int stuckTicks;
    private Vec3 lastPlayerPosition;
    private int navigationFailures;
    private BlockPos miningTarget;
    private Direction miningFace;
    private BlockPos pendingPlacement;
    private int pendingPlacementTicks;
    private int pendingPlacementRetries;

    private boolean shoppingListVisible;

    public String getStatus() {
        if (running) {
            String phaseName = phase == Phase.CLEARING ? "Räumt frei"
                    : phase == Phase.BUILDING ? "Baut" : "Bereitet vor";
            int total = phase == Phase.CLEARING ? clearQueue.size() : buildQueue.size();
            return phaseName + ": " + cursor + "/" + total
                    + " | geräumt: " + cleared
                    + " | gesetzt: " + placed
                    + " | fehlt: " + missingMaterial
                    + " | blockiert: " + blocked;
        }
        return status;
    }

    public String getLoadedFileName() {
        return loadedFile == null ? "Keine Schematik geladen" : loadedFile.getFileName().toString();
    }

    public int getRepeatCount() {
        return repeatCount;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isShoppingListVisible() {
        return shoppingListVisible;
    }

    public void toggleShoppingListVisible() {
        shoppingListVisible = !shoppingListVisible;
    }

    public String getPreviewSummary() {
        if (schematic == null) {
            return "Noch keine Vorschau geladen.";
        }
        return repeatCount + " Kopie(n) nebeneinander entlang X | "
                + buildQueue.size() + " fehlende Zielblöcke | "
                + clearQueue.size() + " Hindernisse zum Entfernen";
    }

    public List<String> getMaterialLines(Minecraft client, int limit) {
        if (requiredMaterials.isEmpty()) {
            return List.of("Materialliste wird beim Start vorbereitet.");
        }

        Map<Block, Integer> owned = new HashMap<>();
        if (client != null && client.player != null) {
            Inventory inventory = client.player.getInventory();
            for (int slot = 0; slot < 36; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem) {
                    owned.merge(blockItem.getBlock(), stack.getCount(), Integer::sum);
                }
            }
        }

        List<Map.Entry<Block, Integer>> materials = new ArrayList<>(requiredMaterials.entrySet());
        materials.sort(Map.Entry.<Block, Integer>comparingByValue().reversed()
                .thenComparing(entry -> entry.getKey().getName().getString()));

        List<String> lines = new ArrayList<>();
        for (Map.Entry<Block, Integer> entry : materials) {
            if (lines.size() >= limit) {
                break;
            }
            int have = owned.getOrDefault(entry.getKey(), 0);
            int missing = Math.max(0, entry.getValue() - have);
            lines.add(entry.getKey().getName().getString() + ": " + entry.getValue()
                    + " benötigt, " + have + " da, " + missing + " fehlt");
        }
        return lines;
    }

    public List<Path> discoverSchematics() {
        Path directory = DataManager.getSchematicsBaseDirectory();
        if (directory == null || !Files.isDirectory(directory)) {
            return List.of();
        }

        try (Stream<Path> paths = Files.walk(directory, 5)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".litematic"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
                    .limit(500).toList();
        } catch (IOException exception) {
            status = "Fehler beim Lesen des Schematics-Ordners: " + exception.getMessage();
            return List.of();
        }
    }

    public boolean load(Path file, Minecraft client) {
        stop(client, false);
        if (client.player == null || client.level == null) {
            status = "Lade eine Schematik in einer geöffneten Welt.";
            return false;
        }

        try {
            LitematicaSchematic loaded = SchematicHolder.getInstance().getOrLoad(file);
            if (loaded == null) {
                status = "Litematica konnte die Datei nicht laden.";
                return false;
            }

            removePreviewPlacements();
            schematic = loaded;
            loadedFile = file;
            baseOrigin = BlockPos.containing(client.player.position());
            rebuildPreviewPlacements();
            clearQueue.clear();
            buildQueue.clear();
            requiredMaterials.clear();
            cursor = 0;
            status = "Geladen: " + schematic.getMetadata().getName()
                    + " – Litematica-Vorschau mit " + repeatCount + " Kopie(n) erstellt.";
            return true;
        } catch (Throwable exception) {
            status = "Fehler beim Laden: " + exception.getClass().getSimpleName()
                    + ": " + exception.getMessage();
            return false;
        }
    }

    public void setRepeatCount(int count, Minecraft client) {
        int clamped = Mth.clamp(count, 1, 16);
        if (running) {
            status = "Wiederholungen können während des Bauens nicht geändert werden.";
            return;
        }
        if (clamped == repeatCount) {
            return;
        }
        repeatCount = clamped;
        if (schematic != null && client != null && client.player != null) {
            rebuildPreviewPlacements();
            status = "Vorschau aktualisiert: " + repeatCount + " Kopie(n) nebeneinander entlang X.";
        }
    }

    private void removePreviewPlacements() {
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        for (SchematicPlacement old : previewPlacements) {
            manager.removeSchematicPlacement(old, false);
        }
        previewPlacements.clear();
    }

    private void rebuildPreviewPlacements() {
        if (schematic == null || baseOrigin == null) {
            return;
        }

        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        SchematicPlacement widthProbe = SchematicPlacement.createFor(
                schematic, baseOrigin, schematic.getMetadata().getName(), true, true);

        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (Box box : widthProbe.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values()) {
            BlockPos a = box.getPos1();
            BlockPos b = box.getPos2();
            if (a == null || b == null) {
                continue;
            }
            minX = Math.min(minX, Math.min(a.getX(), b.getX()));
            maxX = Math.max(maxX, Math.max(a.getX(), b.getX()));
        }

        int width = minX == Integer.MAX_VALUE ? 1 : maxX - minX + 1;
        int spacing = Math.max(1, width + 1);
        for (int i = 0; i < repeatCount; i++) {
            BlockPos origin = baseOrigin.offset(spacing * i, 0, 0);
            String name = repeatCount == 1
                    ? schematic.getMetadata().getName()
                    : schematic.getMetadata().getName() + " #" + (i + 1);
            SchematicPlacement placement = SchematicPlacement.createFor(
                    schematic, origin, name, true, true);
            manager.addSchematicPlacement(placement, false);
            previewPlacements.add(placement);
        }

        if (!previewPlacements.isEmpty()) {
            manager.setSelectedSchematicPlacement(previewPlacements.get(0));
        }
    }

    public void start(Minecraft client) {
        if (running) {
            return;
        }
        if (schematic == null || previewPlacements.isEmpty()) {
            status = "Bitte zuerst eine .litematic-Datei auswählen.";
            return;
        }
        if (client.player == null || client.level == null || client.gameMode == null) {
            status = "Keine aktive Welt gefunden.";
            return;
        }

        // Full movement, excavation and placement automation is deliberately limited
        // to local singleplayer worlds. HugoSMP gets preview/material-list assistance only.
        if (!client.hasSingleplayerServer()) {
            status = "Automatischer Bau ist nur in Einzelspielerwelten aktiv. "
                    + "Im Multiplayer bleibt die Vorschau und Materialliste verfügbar.";
            client.gui.hud.setOverlayMessage(Component.literal(status), false);
            return;
        }

        if (client.player.containerMenu != client.player.inventoryMenu) {
            status = "Bitte zuerst das Inventar oder die Truhe schließen.";
            return;
        }

        clearQueue.clear();
        buildQueue.clear();
        requiredMaterials.clear();
        cursor = 0;
        cleared = placed = missingMaterial = pulledFromInventory = blocked = skipped = 0;
        warmupTicks = SCHEMATIC_WARMUP_TICKS;
        phase = Phase.PREPARING;
        running = true;
        originalSelectedSlot = client.player.getInventory().getSelectedSlot();
        lastAutoSelectedSlot = -1;
        clearNavigation();
        stopMining(client);
        pendingPlacement = null;
        status = "Vorbereitung – prüfe Baufläche und Materialien …";
        client.gui.hud.setOverlayMessage(Component.literal(status), false);
    }

    public void stop(Minecraft client) {
        stop(client, true);
    }

    private void stop(Minecraft client, boolean updateStatus) {
        boolean wasRunning = running;
        running = false;
        phase = Phase.IDLE;
        releaseMovement(client);
        stopMining(client);
        restoreTemporaryInventorySwap(client);

        if (client.player != null && originalSelectedSlot >= 0) {
            Inventory inventory = client.player.getInventory();
            if (lastAutoSelectedSlot < 0 || inventory.getSelectedSlot() == lastAutoSelectedSlot) {
                inventory.setSelectedSlot(originalSelectedSlot);
            }
        }
        originalSelectedSlot = -1;
        lastAutoSelectedSlot = -1;
        pendingPlacement = null;

        if (updateStatus && wasRunning) {
            status = "Gestoppt | geräumt: " + cleared
                    + " | gesetzt: " + placed
                    + " | fehlendes Material: " + missingMaterial
                    + " | blockiert: " + blocked;
            if (client.player != null) {
                client.gui.hud.setOverlayMessage(Component.literal(status), false);
            }
        }
    }

    public void tick(Minecraft client) {
        if (!running) {
            if (client.player == null) {
                clearTemporaryInventoryState();
            } else if (temporaryInventorySlot >= 0
                    && client.player.containerMenu == client.player.inventoryMenu) {
                restoreTemporaryInventorySwap(client);
            }
            return;
        }

        if (client.player == null || client.level == null || client.gameMode == null
                || !client.hasSingleplayerServer()) {
            stop(client, false);
            status = "Gestoppt: Einzelspielerwelt nicht mehr verfügbar.";
            return;
        }
        if (client.gui.screen() != null && !(client.gui.screen() instanceof AutoBuilderScreen)) {
            stop(client, true);
            status = "Gestoppt: anderes Menü geöffnet.";
            return;
        }
        if (client.player.containerMenu != client.player.inventoryMenu) {
            stop(client, true);
            status = "Gestoppt: bitte zuerst das Container-Menü schließen.";
            return;
        }

        if (warmupTicks > 0) {
            warmupTicks--;
            return;
        }

        WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();
        if (schematicWorld == null) {
            stop(client, false);
            status = "Gestoppt: Litematica-Schematicwelt nicht verfügbar.";
            return;
        }

        if (phase == Phase.PREPARING) {
            if (!preparePlan(client, schematicWorld)) {
                stop(client, false);
                return;
            }
            phase = clearQueue.isEmpty() ? Phase.BUILDING : Phase.CLEARING;
            cursor = 0;
            clearNavigation();
            status = clearQueue.isEmpty()
                    ? "Baufläche frei – beginne systematisch mit dem Bau."
                    : "Räume zuerst " + clearQueue.size() + " Hindernisse frei.";
            client.gui.hud.setOverlayMessage(Component.literal(status), false);
            return;
        }

        if (++tickCounter >= 2) {
            tickCounter = 0;
            if (phase == Phase.CLEARING) {
                tickClearing(client);
            } else if (phase == Phase.BUILDING) {
                tickBuilding(client, schematicWorld);
            }
        }
    }

    private int tickCounter;

    private boolean preparePlan(Minecraft client, WorldSchematic schematicWorld) {
        Set<BlockPos> unique = new LinkedHashSet<>();
        long scanned = 0L;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

        try {
            for (SchematicPlacement placement : previewPlacements) {
                for (Box box : placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values()) {
                    BlockPos first = box.getPos1();
                    BlockPos second = box.getPos2();
                    if (first == null || second == null) {
                        continue;
                    }

                    int x1 = Math.min(first.getX(), second.getX());
                    int y1 = Math.min(first.getY(), second.getY());
                    int z1 = Math.min(first.getZ(), second.getZ());
                    int x2 = Math.max(first.getX(), second.getX());
                    int y2 = Math.max(first.getY(), second.getY());
                    int z2 = Math.max(first.getZ(), second.getZ());

                    long volume = (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
                    scanned += volume;
                    if (scanned > MAX_SCAN_BLOCKS) {
                        status = "Schematik zu groß: Sicherheitslimit " + MAX_SCAN_BLOCKS + " Positionen.";
                        return false;
                    }

                    minX = Math.min(minX, x1);
                    minY = Math.min(minY, y1);
                    minZ = Math.min(minZ, z1);
                    maxX = Math.max(maxX, x2);
                    maxY = Math.max(maxY, y2);
                    maxZ = Math.max(maxZ, z2);

                    for (int y = y1; y <= y2; y++) {
                        for (int z = z1; z <= z2; z++) {
                            for (int x = x1; x <= x2; x++) {
                                unique.add(new BlockPos(x, y, z));
                            }
                        }
                    }
                }
            }
        } catch (Throwable exception) {
            status = "Konnte Litematica-Bereiche nicht lesen: " + exception.getMessage();
            return false;
        }

        if (unique.isEmpty()) {
            status = "Die Litematica-Platzierungen enthalten keine aktivierten Bereiche.";
            return false;
        }

        final int boundsMinX = minX;
        final int boundsMinY = minY;
        final int boundsMinZ = minZ;
        final int boundsMaxX = maxX;
        final int boundsMaxY = maxY;
        final int boundsMaxZ = maxZ;

        for (BlockPos pos : unique) {
            if (!client.level.isInWorldBounds(pos) || !client.level.hasChunkAt(pos)) {
                skipped++;
                continue;
            }

            BlockState wanted = schematicWorld.getBlockState(pos);
            BlockState current = client.level.getBlockState(pos);

            if (!current.isAir() && !current.canBeReplaced() && !current.equals(wanted)) {
                if (isProtectedBlock(current) || !current.getFluidState().isEmpty()) {
                    blocked++;
                } else {
                    clearQueue.add(pos);
                }
            }

            if (wanted != null && !wanted.isAir() && !current.equals(wanted)) {
                buildQueue.add(pos);
                requiredMaterials.merge(wanted.getBlock(), 1, Integer::sum);
            }
        }

        // Open the outer shell first. This makes inner obstructions reachable.
        clearQueue.sort(Comparator
                .comparingInt((BlockPos p) -> surfaceDepth(p, boundsMinX, boundsMinY, boundsMinZ,
                        boundsMaxX, boundsMaxY, boundsMaxZ))
                .thenComparingInt(BlockPos::getY)
                .thenComparingInt(BlockPos::getZ)
                .thenComparingInt(BlockPos::getX));

        // Build low layers first, then rows in a repeatable Z/X order.
        buildQueue.sort(Comparator.comparingInt((BlockPos p) -> p.getY())
                .thenComparingInt(p -> p.getZ())
                .thenComparingInt(p -> p.getX()));

        if (buildQueue.isEmpty() && clearQueue.isEmpty()) {
            status = "Alles stimmt bereits mit der Litematica überein.";
            return false;
        }

        status = "Plan bereit: " + clearQueue.size() + " Hindernisse, "
                + buildQueue.size() + " Zielblöcke, " + skipped + " nicht geladene Positionen.";
        return true;
    }

    private int surfaceDepth(BlockPos pos, int minX, int minY, int minZ,
                             int maxX, int maxY, int maxZ) {
        return Math.min(Math.min(Math.min(pos.getX() - minX, maxX - pos.getX()),
                        Math.min(pos.getY() - minY, maxY - pos.getY())),
                Math.min(pos.getZ() - minZ, maxZ - pos.getZ()));
    }

    private void tickClearing(Minecraft client) {
        if (cursor >= clearQueue.size()) {
            phase = Phase.BUILDING;
            cursor = 0;
            clearNavigation();
            stopMining(client);
            releaseMovement(client);
            status = "Fläche freigeräumt – beginne den Schicht-für-Schicht-Bau.";
            client.gui.hud.setOverlayMessage(Component.literal(status), false);
            return;
        }

        BlockPos pos = clearQueue.get(cursor);
        if (!client.level.isInWorldBounds(pos) || !client.level.hasChunkAt(pos)) {
            skipped++;
            advanceClearTarget(client);
            return;
        }

        BlockState current = client.level.getBlockState(pos);
        WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();
        BlockState wanted = schematicWorld == null ? Blocks.AIR.defaultBlockState()
                : schematicWorld.getBlockState(pos);

        if (current.isAir() || current.canBeReplaced() || current.equals(wanted)) {
            advanceClearTarget(client);
            return;
        }
        if (isProtectedBlock(current) || !current.getFluidState().isEmpty()) {
            blocked++;
            advanceClearTarget(client);
            return;
        }

        if (!withinReach(client.player, pos)) {
            NavigationResult navigation = navigateTo(client, pos);
            if (navigation == NavigationResult.FAILED) {
                blocked++;
                status = "Kein sicherer Weg zu " + pos.toShortString() + " – übersprungen.";
                advanceClearTarget(client);
            }
            return;
        }

        releaseMovement(client);
        if (!lookAt(client.player, Vec3.atCenterOf(pos))) {
            return;
        }

        Direction face = faceFromPlayer(client.player, pos);
        if (!pos.equals(miningTarget)) {
            stopMining(client);
            miningTarget = pos;
            miningFace = face;
            client.gameMode.startDestroyBlock(pos, face);
            return;
        }

        client.gameMode.continueDestroyBlock(pos, miningFace == null ? face : miningFace);
        BlockState after = client.level.getBlockState(pos);
        if (after.isAir() || after.canBeReplaced()) {
            stopMining(client);
            cleared++;
            advanceClearTarget(client);
            client.gui.hud.setOverlayMessage(
                    Component.literal("Freigemacht: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                    false);
        }
    }

    private void advanceClearTarget(Minecraft client) {
        stopMining(client);
        cursor++;
        clearNavigation();
        if (client.player != null && cursor % 12 == 0) {
            client.gui.hud.setOverlayMessage(
                    Component.literal("Fläche freiräumen: " + cursor + "/" + clearQueue.size()), false);
        }
    }

    private void tickBuilding(Minecraft client, WorldSchematic schematicWorld) {
        if (cursor >= buildQueue.size()) {
            stop(client, false);
            status = "Fertig! Geräumt: " + cleared + " | gesetzt: " + placed
                    + " | Material fehlte: " + missingMaterial
                    + " | blockiert: " + blocked
                    + " | übersprungen: " + skipped;
            client.gui.hud.setOverlayMessage(Component.literal(status), false);
            return;
        }

        BlockPos pos = buildQueue.get(cursor);
        BlockState wanted = schematicWorld.getBlockState(pos);
        BlockState current = client.level.getBlockState(pos);

        if (!client.level.isInWorldBounds(pos) || !client.level.hasChunkAt(pos)) {
            skipped++;
            advanceBuildTarget(client);
            return;
        }

        if (wanted == null || wanted.isAir() || current.equals(wanted)) {
            advanceBuildTarget(client);
            return;
        }

        if (!current.isAir() && !current.canBeReplaced()) {
            // Something may have changed after the preparation scan. Remove it safely
            // before trying to place the schematic block.
            if (isProtectedBlock(current) || !current.getFluidState().isEmpty()) {
                blocked++;
                advanceBuildTarget(client);
                return;
            }
            if (!withinReach(client.player, pos)) {
                NavigationResult navigation = navigateTo(client, pos);
                if (navigation == NavigationResult.FAILED) {
                    blocked++;
                    advanceBuildTarget(client);
                }
                return;
            }
            releaseMovement(client);
            if (!lookAt(client.player, Vec3.atCenterOf(pos))) {
                return;
            }
            Direction face = faceFromPlayer(client.player, pos);
            if (!pos.equals(miningTarget)) {
                stopMining(client);
                miningTarget = pos;
                miningFace = face;
                client.gameMode.startDestroyBlock(pos, face);
            } else {
                client.gameMode.continueDestroyBlock(pos, miningFace == null ? face : miningFace);
                if (client.level.getBlockState(pos).isAir()) {
                    stopMining(client);
                    cleared++;
                }
            }
            return;
        }

        if (pendingPlacement != null && pendingPlacement.equals(pos)) {
            if (client.level.getBlockState(pos).equals(wanted)) {
                placed++;
                advanceBuildTarget(client);
                return;
            }
            if (++pendingPlacementTicks <= 8) {
                return;
            }
            if (pendingPlacementRetries >= MAX_PLACE_RETRIES) {
                blocked++;
                status = "Platzierung fehlgeschlagen: " + pos.toShortString();
                advanceBuildTarget(client);
                return;
            }
            pendingPlacementRetries++;
            pendingPlacementTicks = 0;
            pendingPlacement = null;
        }

        if (!withinReach(client.player, pos)) {
            NavigationResult navigation = navigateTo(client, pos);
            if (navigation == NavigationResult.FAILED) {
                blocked++;
                status = "Kein sicherer Weg zum Bauplatz " + pos.toShortString() + ".";
                advanceBuildTarget(client);
            }
            return;
        }

        releaseMovement(client);
        BlockHitResult hit = findSupport(client, pos);
        if (hit == null) {
            blocked++;
            advanceBuildTarget(client);
            return;
        }

        int slot = findOrPrepareHotbarSlot(client, wanted);
        if (slot < 0) {
            missingMaterial++;
            advanceBuildTarget(client);
            return;
        }

        if (!lookAt(client.player, hit.getLocation())) {
            return;
        }

        Inventory inventory = client.player.getInventory();
        if (originalSelectedSlot < 0) {
            originalSelectedSlot = inventory.getSelectedSlot();
        }
        inventory.setSelectedSlot(slot);
        lastAutoSelectedSlot = slot;

        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
        pendingPlacement = pos;
        pendingPlacementTicks = 0;
        client.gui.hud.setOverlayMessage(
                Component.literal("Setze " + wanted.getBlock().getName().getString()
                        + " bei " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                false);
    }

    private void advanceBuildTarget(Minecraft client) {
        restoreTemporaryInventorySwap(client);
        cursor++;
        pendingPlacement = null;
        pendingPlacementTicks = 0;
        pendingPlacementRetries = 0;
        clearNavigation();
        stopMining(client);
        if (client.player != null && cursor % 16 == 0) {
            client.gui.hud.setOverlayMessage(
                    Component.literal("Baufortschritt: " + cursor + "/" + buildQueue.size()), false);
        }
    }

    private NavigationResult navigateTo(Minecraft client, BlockPos target) {
        LocalPlayer player = client.player;
        if (withinReach(player, target)) {
            releaseMovement(client);
            clearNavigation();
            return NavigationResult.REACHED;
        }

        if (!target.equals(navigationTarget)) {
            clearNavigation();
            navigationTarget = target;
            navigationPath = LocalNavigator.findPath(client.level, player.blockPosition(), target);
            navigationIndex = 0;
            stuckTicks = 0;
            lastPlayerPosition = player.position();
            if (navigationPath == null) {
                return NavigationResult.FAILED;
            }
        }

        if (navigationIndex >= navigationPath.size()) {
            return withinReach(player, target) ? NavigationResult.REACHED : NavigationResult.FAILED;
        }

        BlockPos waypoint = navigationPath.get(navigationIndex);
        double dx = waypoint.getX() + 0.5 - player.getX();
        double dz = waypoint.getZ() + 0.5 - player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (distance < 0.32 && Math.abs(waypoint.getY() - player.getBlockY()) <= 1) {
            navigationIndex++;
            if (navigationIndex >= navigationPath.size()) {
                releaseMovement(client);
                return withinReach(player, target) ? NavigationResult.REACHED : NavigationResult.FAILED;
            }
            waypoint = navigationPath.get(navigationIndex);
            dx = waypoint.getX() + 0.5 - player.getX();
            dz = waypoint.getZ() + 0.5 - player.getZ();
        }

        double moveDistance = player.position().distanceTo(lastPlayerPosition);
        if (moveDistance < 0.025) {
            stuckTicks++;
        } else {
            stuckTicks = 0;
            lastPlayerPosition = player.position();
        }

        if (stuckTicks > MAX_STUCK_TICKS) {
            clearNavigation();
            return NavigationResult.FAILED;
        }

        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        player.setYRot(yaw);
        player.setXRot(0.0F);
        boolean jump = waypoint.getY() > player.getBlockY() && player.onGround();
        writeMovement(player, 0.0F, 1.0F, jump);
        return NavigationResult.MOVING;
    }

    private void writeMovement(LocalPlayer player, float strafe, float forward, boolean jump) {
        player.input.keyPresses = new Input(
                forward > 0.05F,
                forward < -0.05F,
                strafe > 0.05F,
                strafe < -0.05F,
                jump,
                false,
                true
        );
        ((ClientInputAccessor) player.input).autobuilder$setMoveVector(new Vec2(strafe, forward));
    }

    private void releaseMovement(Minecraft client) {
        if (client.player != null) {
            LocalPlayer player = client.player;
            player.input.keyPresses = new Input(false, false, false, false, false, false, false);
            ((ClientInputAccessor) player.input).autobuilder$setMoveVector(Vec2.ZERO);
        }
    }

    private boolean withinReach(LocalPlayer player, BlockPos target) {
        return player.getEyePosition().distanceTo(Vec3.atCenterOf(target)) <= INTERACTION_RANGE;
    }

    private boolean lookAt(LocalPlayer player, Vec3 point) {
        Vec3 eye = player.getEyePosition();
        Vec3 delta = point.subtract(eye);
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float wantedYaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0);
        float wantedPitch = (float) -Math.toDegrees(Math.atan2(delta.y, horizontal));

        float yawDelta = Mth.wrapDegrees(wantedYaw - player.getYRot());
        float pitchDelta = wantedPitch - player.getXRot();
        float maxTurn = 18.0F;
        player.setYRot(player.getYRot() + Mth.clamp(yawDelta, -maxTurn, maxTurn));
        player.setXRot(player.getXRot() + Mth.clamp(pitchDelta, -maxTurn, maxTurn));
        return Math.abs(yawDelta) < 2.5F && Math.abs(pitchDelta) < 2.5F;
    }

    private Direction faceFromPlayer(LocalPlayer player, BlockPos target) {
        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(target);
        double dx = eye.x - center.x;
        double dy = eye.y - center.y;
        double dz = eye.z - center.z;
        if (Math.abs(dx) >= Math.abs(dy) && Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0.0 ? Direction.EAST : Direction.WEST;
        }
        if (Math.abs(dy) >= Math.abs(dz)) {
            return dy >= 0.0 ? Direction.UP : Direction.DOWN;
        }
        return dz >= 0.0 ? Direction.SOUTH : Direction.NORTH;
    }

    private BlockHitResult findSupport(Minecraft client, BlockPos target) {
        for (Direction side : Direction.values()) {
            BlockPos neighbour = target.relative(side.getOpposite());
            if (!client.level.hasChunkAt(neighbour)) {
                continue;
            }
            BlockState neighbourState = client.level.getBlockState(neighbour);
            if (neighbourState.isAir() || neighbourState.canBeReplaced()
                    || neighbourState.getCollisionShape(client.level, neighbour).isEmpty()) {
                continue;
            }

            Direction face = side;
            Vec3 hitLocation = Vec3.atCenterOf(neighbour).add(
                    face.getStepX() * 0.5,
                    face.getStepY() * 0.5,
                    face.getStepZ() * 0.5
            );
            return new BlockHitResult(hitLocation, face, neighbour, false);
        }
        return null;
    }

    private boolean isProtectedBlock(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.BEDROCK
                || block == Blocks.BARRIER
                || block == Blocks.END_PORTAL
                || block == Blocks.END_PORTAL_FRAME
                || block == Blocks.REINFORCED_DEEPSLATE;
    }

    private int findOrPrepareHotbarSlot(Minecraft client, BlockState wanted) {
        Inventory inventory = client.player.getInventory();

        if (temporaryInventorySlot >= 0 && temporaryBlock == wanted.getBlock()) {
            ItemStack stack = inventory.getItem(temporaryHotbarSlot);
            if (isWantedBlock(stack, wanted)) {
                return temporaryHotbarSlot;
            }
        }

        if (temporaryInventorySlot >= 0) {
            restoreTemporaryInventorySwap(client);
        }

        for (int slot = 0; slot < 9; slot++) {
            if (isWantedBlock(inventory.getItem(slot), wanted)) {
                return slot;
            }
        }

        for (int inventorySlot = 9; inventorySlot < 36; inventorySlot++) {
            if (!isWantedBlock(inventory.getItem(inventorySlot), wanted)) {
                continue;
            }

            int hotbarTarget = findEmptyHotbarSlot(inventory);
            if (hotbarTarget < 0) {
                hotbarTarget = originalSelectedSlot >= 0
                        ? originalSelectedSlot : inventory.getSelectedSlot();
            }

            client.gameMode.handleContainerInput(
                    client.player.inventoryMenu.containerId,
                    inventorySlot,
                    hotbarTarget,
                    ContainerInput.SWAP,
                    client.player
            );

            temporaryInventorySlot = inventorySlot;
            temporaryHotbarSlot = hotbarTarget;
            temporaryBlock = wanted.getBlock();
            pulledFromInventory++;
            return hotbarTarget;
        }

        return -1;
    }

    private boolean isWantedBlock(ItemStack stack, BlockState wanted) {
        return !stack.isEmpty()
                && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() == wanted.getBlock();
    }

    private int findEmptyHotbarSlot(Inventory inventory) {
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private void restoreTemporaryInventorySwap(Minecraft client) {
        if (temporaryInventorySlot < 0 || temporaryHotbarSlot < 0) {
            return;
        }
        if (client.player != null && client.gameMode != null
                && client.player.containerMenu == client.player.inventoryMenu) {
            client.gameMode.handleContainerInput(
                    client.player.inventoryMenu.containerId,
                    temporaryInventorySlot,
                    temporaryHotbarSlot,
                    ContainerInput.SWAP,
                    client.player
            );
            clearTemporaryInventoryState();
        }
    }

    private void clearTemporaryInventoryState() {
        temporaryInventorySlot = -1;
        temporaryHotbarSlot = -1;
        temporaryBlock = null;
    }

    private void clearNavigation() {
        navigationTarget = null;
        navigationPath = List.of();
        navigationIndex = 0;
        stuckTicks = 0;
        lastPlayerPosition = null;
        navigationFailures = 0;
    }

    private void stopMining(Minecraft client) {
        if (client != null && client.gameMode != null && miningTarget != null) {
            client.gameMode.stopDestroyBlock();
        }
        miningTarget = null;
        miningFace = null;
    }
}
