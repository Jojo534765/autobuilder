package io.github.jojo534765.autobuilder.builder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class BuilderEngine {
    private static final long MAX_SCAN_BLOCKS = 500_000L;
    private static final int ACTION_INTERVAL_TICKS = 3;
    private static final int SCHEMATIC_WARMUP_TICKS = 30;

    private SchematicPlacement placement;
    private Path loadedFile;
    private final List<BlockPos> work = new ArrayList<>();
    private boolean running;
    private int cursor;
    private int tickCounter;
    private int warmupTicks;
    private int attempted;
    private int missingMaterial;
    private int blocked;
    private int skipped;
    private int originalSelectedSlot = -1;
    private int lastAutoSelectedSlot = -1;
    private String status = "Noch keine Litematica geladen.";

    public String getStatus() {
        if (running) {
            return "Baut: " + cursor + "/" + work.size()
                    + " | Versuche: " + attempted
                    + " | Material fehlt: " + missingMaterial
                    + " | blockiert: " + blocked;
        }
        return status;
    }

    public String getLoadedFileName() {
        return loadedFile == null ? "Keine Schematik geladen" : loadedFile.getFileName().toString();
    }

    public boolean isRunning() {
        return running;
    }

    public List<Path> discoverSchematics() {
        Path directory = DataManager.getSchematicsBaseDirectory();
        if (directory == null || !Files.isDirectory(directory)) return List.of();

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
            LitematicaSchematic schematic = SchematicHolder.getInstance().getOrLoad(file);
            if (schematic == null) {
                status = "Litematica konnte die Datei nicht laden.";
                return false;
            }

            String name = schematic.getMetadata().getName();
            BlockPos origin = BlockPos.containing(client.player.position());
            SchematicPlacement newPlacement =
                    SchematicPlacement.createFor(schematic, origin, name, true, true);

            SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
            manager.addSchematicPlacement(newPlacement, true);
            manager.setSelectedSchematicPlacement(newPlacement);

            placement = newPlacement;
            loadedFile = file;
            work.clear();
            cursor = attempted = missingMaterial = blocked = skipped = 0;
            status = "Geladen: " + name + " – Platzierung an deiner Position erstellt.";
            return true;
        } catch (Throwable exception) {
            status = "Fehler beim Laden: " + exception.getClass().getSimpleName()
                    + ": " + exception.getMessage();
            return false;
        }
    }

    public void start(Minecraft client) {
        if (running) return;
        if (placement == null) {
            status = "Bitte zuerst eine .litematic-Datei auswählen.";
            return;
        }
        if (client.player == null || client.level == null || client.gameMode == null) {
            status = "Keine aktive Welt gefunden.";
            return;
        }

        WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();
        if (schematicWorld == null) {
            status = "Litematica-Schematicwelt ist noch nicht verfügbar.";
            return;
        }

        work.clear();
        long volume = 0L;
        try {
            for (Box box : placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values()) {
                BlockPos first = box.getPos1();
                BlockPos second = box.getPos2();
                if (first == null || second == null) continue;

                int minX = Math.min(first.getX(), second.getX());
                int minY = Math.min(first.getY(), second.getY());
                int minZ = Math.min(first.getZ(), second.getZ());
                int maxX = Math.max(first.getX(), second.getX());
                int maxY = Math.max(first.getY(), second.getY());
                int maxZ = Math.max(first.getZ(), second.getZ());

                volume += (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
                if (volume > MAX_SCAN_BLOCKS) {
                    work.clear();
                    status = "Schematik überschreitet den Sicherheitsgrenzwert von "
                            + MAX_SCAN_BLOCKS + " Positionen.";
                    return;
                }

                // Bottom-up order helps with gravity blocks and support-dependent placement.
                for (int y = minY; y <= maxY; y++)
                    for (int z = minZ; z <= maxZ; z++)
                        for (int x = minX; x <= maxX; x++)
                            work.add(new BlockPos(x, y, z));
            }
        } catch (Throwable exception) {
            work.clear();
            status = "Konnte die Platzierung nicht lesen: " + exception.getMessage();
            return;
        }

        if (work.isEmpty()) {
            status = "Die Platzierung enthält keine aktivierten Bereiche.";
            return;
        }

        cursor = attempted = missingMaterial = blocked = skipped = 0;
        tickCounter = 0;
        warmupTicks = SCHEMATIC_WARMUP_TICKS;
        originalSelectedSlot = client.player.getInventory().selected;
        lastAutoSelectedSlot = -1;
        running = true;
        status = "Vorbereitung – warte auf Litematica-Vorschau …";
        client.player.displayClientMessage(Component.literal(status), true);
    }

    public void stop(Minecraft client) {
        stop(client, true);
    }

    private void stop(Minecraft client, boolean updateStatus) {
        boolean wasRunning = running;
        running = false;

        if (client.player != null && originalSelectedSlot >= 0) {
            Inventory inventory = client.player.getInventory();
            if (lastAutoSelectedSlot < 0 || inventory.selected == lastAutoSelectedSlot)
                inventory.selected = originalSelectedSlot;
        }
        originalSelectedSlot = -1;
        lastAutoSelectedSlot = -1;

        if (updateStatus && wasRunning) {
            status = "Gestoppt bei " + cursor + "/" + work.size()
                    + " | Versuche: " + attempted
                    + " | Material fehlt: " + missingMaterial
                    + " | blockiert: " + blocked;
            if (client.player != null)
                client.player.displayClientMessage(Component.literal(status), true);
        }
    }

    public void tick(Minecraft client) {
        if (!running) return;
        if (client.player == null || client.level == null || client.gameMode == null) {
            stop(client, false);
            status = "Gestoppt: keine aktive Welt mehr.";
            return;
        }
        if (warmupTicks > 0) {
            warmupTicks--;
            return;
        }
        if (++tickCounter < ACTION_INTERVAL_TICKS) return;
        tickCounter = 0;

        WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();
        if (schematicWorld == null) {
            stop(client, false);
            status = "Gestoppt: Litematica-Schematicwelt nicht verfügbar.";
            return;
        }

        int safetySkips = 0;
        while (cursor < work.size() && safetySkips++ < 250) {
            BlockPos pos = work.get(cursor++);

            if (!client.level.isInWorldBounds(pos) || !client.level.hasChunkAt(pos)) {
                skipped++;
                continue;
            }

            BlockState wanted = schematicWorld.getBlockState(pos);
            if (wanted == null || wanted.isAir()) continue;

            BlockState current = client.level.getBlockState(pos);
            if (current.equals(wanted)) continue;
            if (!current.isAir() && !current.canBeReplaced()) {
                blocked++;
                continue;
            }

            int slot = findHotbarSlot(client, wanted);
            if (slot < 0) {
                missingMaterial++;
                continue;
            }

            BlockHitResult hit = findSupport(client, pos);
            if (hit == null) {
                blocked++;
                continue;
            }

            Inventory inventory = client.player.getInventory();
            if (originalSelectedSlot < 0) originalSelectedSlot = inventory.selected;
            inventory.selected = slot;
            lastAutoSelectedSlot = slot;

            client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
            client.player.swing(InteractionHand.MAIN_HAND);
            attempted++;
            client.player.displayClientMessage(
                    Component.literal("AutoBuilder: " + wanted.getBlock().getName().getString()
                            + " bei " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), true);
            break;
        }

        if (cursor >= work.size()) {
            stop(client, false);
            status = "Prüfung beendet: " + work.size() + " Positionen, "
                    + attempted + " Platzierungsversuche, " + missingMaterial
                    + " ohne Material, " + blocked + " blockiert, " + skipped + " nicht geladen.";
            client.player.displayClientMessage(Component.literal(status), true);
        }
    }

    private int findHotbarSlot(Minecraft client, BlockState wanted) {
        Inventory inventory = client.player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem
                    && blockItem.getBlock() == wanted.getBlock()) return slot;
        }
        return -1;
    }

    private BlockHitResult findSupport(Minecraft client, BlockPos target) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = target.relative(direction);
            if (!client.level.hasChunkAt(neighbour)) continue;

            BlockState neighbourState = client.level.getBlockState(neighbour);
            if (!neighbourState.isAir() && !neighbourState.canBeReplaced()) {
                return new BlockHitResult(Vec3.atCenterOf(neighbour),
                        direction.getOpposite(), neighbour, false);
            }
        }
        return null;
    }
}
