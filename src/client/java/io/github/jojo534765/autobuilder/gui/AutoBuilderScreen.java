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
        int left = width / 2 - 150;
        int top = Math.max(12, height / 2 - 142);

        addRenderableWidget(Button.builder(
                Component.literal(engine.isRunning() ? "Stoppen" : "Starten"),
                button -> {
                    if (engine.isRunning()) engine.stop(minecraft);
                    else engine.start(minecraft);
                    reopen();
                }).bounds(left, top + 50, 145, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Dateien aktualisieren"),
                button -> { refreshFiles(); reopen(); })
                .bounds(left + 155, top + 50, 145, 20).build());

        int start = page * FILES_PER_PAGE;
        int end = Math.min(start + FILES_PER_PAGE, schematics.size());
        for (int index = start; index < end; index++) {
            Path file = schematics.get(index);
            addRenderableWidget(Button.builder(Component.literal(file.getFileName().toString()),
                    button -> { engine.load(file, minecraft); reopen(); })
                    .bounds(left, top + 82 + (index - start) * 23, 300, 20).build());
        }

        addRenderableWidget(Button.builder(Component.literal("Zurück"),
                button -> { page = Math.max(0, page - 1); reopen(); })
                .bounds(left, top + 202, 90, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Weiter"),
                button -> {
                    int pages = Math.max(1, (schematics.size() + FILES_PER_PAGE - 1) / FILES_PER_PAGE);
                    page = Math.min(pages - 1, page + 1);
                    reopen();
                }).bounds(left + 100, top + 202, 90, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Schließen"),
                button -> onClose()).bounds(left + 200, top + 202, 100, 20).build());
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
        int left = width / 2 - 145;
        int top = Math.max(12, height / 2 - 142);

        graphics.text(font, "Status: " + engine.getStatus(), left, top + 15, 0xFFFFFFFF, true);
        graphics.text(font, "Geladen: " + engine.getLoadedFileName(), left, top + 31, 0xFFB8D7FF, true);
        if (schematics.isEmpty()) {
            graphics.text(font, "Keine .litematic-Dateien im Schematics-Ordner gefunden.",
                    left, top + 91, 0xFFFFD27F, true);
        }

        int pages = Math.max(1, (schematics.size() + FILES_PER_PAGE - 1) / FILES_PER_PAGE);
        graphics.text(font, "Seite " + (page + 1) + "/" + pages
                + " | Taste V öffnet/schließt das Menü", left, top + 230, 0xFFB8B8B8, true);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
