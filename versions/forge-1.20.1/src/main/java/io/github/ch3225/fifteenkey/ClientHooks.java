package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.XercaBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** 在原 Music Maker 乐器界面上加“十五键模式”按钮；上次用的是十五键模式时直接切过去。 */
public final class ClientHooks {
    private ClientHooks() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!XercaBridge.isInstrumentScreen(screen)) {
            return;
        }
        if (XercaBridge.fifteenKeyMode) {
            openFifteenKey(screen);
            return;
        }
        event.addListener(Button.builder(Component.translatable("fifteen_key_ensemble.toggle_fifteen_key"), b -> openFifteenKey(screen))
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
