package io.github.jojo534765.autobuilder.gui;

import java.nio.file.Path;
import java.util.List;

import io.github.jojo534765.autobuilder.builder.BuilderEngine;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class AutoBuilderScreen extends Screen {
    private static final int FILES_PER_PAGE = 5;
    private final Screen parent;
    private final BuilderEngine engine;
    private List<Path> schematics = List.of();
    private int page;

    public AutoBuilderScreen(Screen parent, BuilderEngine engine) {
        super(Component.translatable("screen.autobuilder.title"));
        this.parent = parent;
        this.engine = engine;
    }

    @Override
    protected void init() {
        refreshFiles();

        int left = width / 2 - 160;
        int top = Math.max(12, height / 2 - 160);

        addRenderableWidget(Button.builder(Component.literal("−"),
                button -> {
                    engine.setRepeatCount(engine.getRepeatCount() - 1, minecraft);
                    reopen();
                }).bounds(left, top + 36, 24, 20).build());

        addRenderableWidget(Button.builder(Component.literal("+"),
                button -> {
                    engine.setRepeatCount(engine.getRepeatCount() + 1, minecraft);
                    reopen();
                }).bounds(left + 276, top + 36, 24, 20).build());

        addRenderableWidget(Button.builder(
                Component.literal(engine.isRunning() ? "Stoppen" : "Starten"),
                button -> {
                    if (engine.isRunning()) {
                        engine.stop(minecraft);
                    } else {
                        engine.start(minecraft);
                    }
                    reopen();
                }).bounds(left, top + 64, 145, 20).build());

        addRenderableWidget(Button.builder(
                Component.literal(engine.isShoppingListVisible() ? "Materialliste: Ein" : "Materialliste: Aus"),
                button -> {
                    engine.toggleShoppingListVisible();
                    reopen();
                }).bounds(left + 155, top + 64, 145, 20).build());

        int start = page * FILES_PER_PAGE;
        int end = Math.min(start + FILES_PER_PAGE, schematics.size());
        for (int index = start; index < end; index++) {
            Path file = schematics.get(index);
            addRenderableWidget(Button.builder(Component.literal(file.getFileName().toString()),
                    button -> {
                        engine.load(file, minecraft);
                        reopen();
                    }).bounds(left, top + 96 + (index - start) * 23, 300, 20).build());
        }

        addRenderableWidget(Button.builder(Component.literal("Zurück"),
                button -> {
                    page = Math.max(0, page - 1);
                    reopen();
                }).bounds(left, top + 218, 90, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Weiter"),
                button -> {
                    int pages = Math.max(1, (schematics.size() + FILES_PER_PAGE - 1) / FILES_PER_PAGE);
                    page = Math.min(pages - 1, page + 1);
                    reopen();
                }).bounds(left + 100, top + 218, 90, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Schließen"),
                button -> onClose()).bounds(left + 200, top + 218, 100, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Dateien aktualisieren"),
                button -> {
                    refreshFiles();
                    reopen();
                }).bounds(left, top + 244, 145, 20).build());
    }

    private void refreshFiles() {
        schematics = engine.discoverSchematics();
        int pages = Math.max(1, (schematics.size() + FILES_PER_PAGE - 1) / FILES_PER_PAGE);
        page = Math.min(page, pages - 1);
    }

    private void reopen() {
        minecraft.gui.setScreen(new AutoBuilderScreen(parent, engine));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        int left = width / 2 - 155;
        int top = Math.max(12, height / 2 - 160);

        graphics.text(font, "Status: " + engine.getStatus(), left, top + 12, 0xFFFFFFFF, true);
        graphics.text(font, "Geladen: " + engine.getLoadedFileName(), left, top + 27, 0xFFB8D7FF, true);
        graphics.text(font, "Kopien nebeneinander (X): " + engine.getRepeatCount()
                + "  |  Vorschau: alle Kopien in Litematica", left + 35, top + 41, 0xFFFFFFFF, true);
        graphics.text(font, engine.getPreviewSummary(), left, top + 89, 0xFFFFD27F, true);

        if (schematics.isEmpty()) {
            graphics.text(font, "Keine .litematic-Dateien im Schematics-Ordner gefunden.",
                    left, top + 115, 0xFFFFD27F, true);
        }

        if (engine.isShoppingListVisible()) {
            int y = top + 210;
            graphics.text(font, "Fehlende Materialien (bitte manuell kaufen):", left, y, 0xFFFFD27F, true);
            for (String line : engine.getMaterialLines(minecraft, 4)) {
                y += 12;
                graphics.text(font, line, left, y, 0xFFFFFFFF, true);
            }
            graphics.text(font, "HugoSMP: nur Einkaufshilfe – kein automatischer Kauf.", left, y + 13, 0xFFFFA0A0, true);
        }

        int pages = Math.max(1, (schematics.size() + FILES_PER_PAGE - 1) / FILES_PER_PAGE);
        graphics.text(font, "Seite " + (page + 1) + "/" + pages
                + " | Auto-Bewegung/Abbau/Druck nur im Einzelspieler",
                left, top + 280, 0xFFB8B8B8, true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
