package io.github.ch3225.fifteenkey.mixin.client;

import io.github.ch3225.fifteenkey.play.client.PlaybackClientEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 Forge 的客户端 LevelEvent.Unload 和 ClientPlayerNetworkEvent.LoggingOut（Forge 也在这两个方法里发）。 */
@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void fifteen_key_ensemble$setLevel(ClientLevel level, CallbackInfo ci) {
        PlaybackClientEvents.onLevelUnload();
    }

    @Inject(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    private void fifteen_key_ensemble$clearLevel(Screen screen, CallbackInfo ci) {
        PlaybackClientEvents.onLevelUnload();
        PlaybackClientEvents.onLoggingOut();
    }
}
