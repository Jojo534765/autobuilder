package io.github.jojo534765.autobuilder;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.jojo534765.autobuilder.builder.BuilderEngine;
import io.github.jojo534765.autobuilder.gui.AutoBuilderScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class AutoBuilderClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("autobuilder", "main"));

    private static final KeyMapping OPEN_MENU = KeyMappingHelper.registerKeyMapping(
            new KeyMapping("key.autobuilder.open_menu", InputConstants.Type.KEYBOARD,
                    InputConstants.KEY_V, CATEGORY));

    private final BuilderEngine engine = new BuilderEngine();

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private void onClientTick(Minecraft client) {
        while (OPEN_MENU.consumeClick()) {
            if (client.gui.screen() instanceof AutoBuilderScreen) {
                client.gui.setScreen(null);
            } else {
                client.gui.setScreen(new AutoBuilderScreen(client.gui.screen(), engine));
            }
        }
        engine.tick(client);
    }
}
