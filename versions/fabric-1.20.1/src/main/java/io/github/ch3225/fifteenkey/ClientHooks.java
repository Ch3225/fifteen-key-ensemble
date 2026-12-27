package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.XercaBridge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 在原 Music Maker 乐器界面上加“十五键模式”按钮；上次用的是十五键模式时直接切过去。 */
public final class ClientHooks {
    private ClientHooks() {
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> onScreenInit(screen));
    }

    private static void onScreenInit(Screen screen) {
        if (!XercaBridge.isInstrumentScreen(screen)) {
            return;
        }
        if (XercaBridge.fifteenKeyMode) {
            openFifteenKey(screen);
            return;
        }
        Screens.getButtons(screen).add(
                Button.builder(Component.translatable("fifteen_key_ensemble.toggle_fifteen_key"), b -> openFifteenKey(screen))
                        .bounds(screen.width - 100, 10, 80, 20)
                        .tooltip(Tooltip.create(Component.translatable("fifteen_key_ensemble.toggle_fifteen_key.tooltip")))
                        .build());
    }

    private static void openFifteenKey(Screen original) {
        XercaBridge bridge = XercaBridge.create(original);
        if (bridge == null) {
            XercaBridge.fifteenKeyMode = false;
            return;
        }
        XercaBridge.fifteenKeyMode = true;
        Minecraft.getInstance().setScreen(new FifteenKeyScreen(bridge, original));
    }
}
