package io.github.ch3225.fifteenkey.mixin.client;

import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 对应 NeoForge 的客户端 LevelEvent.Unload（它在这三个方法里、旧世界不为空时发）和
 * ClientPlayerNetworkEvent.LoggingOut（在 disconnect 里发）。
 */
@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Shadow
    @Nullable
    public ClientLevel level;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void fifteen_key_ensemble$setLevel(ClientLevel newLevel, ReceivingLevelScreen.Reason reason, CallbackInfo ci) {
        fifteen_key_ensemble$levelUnload();
    }

    @Inject(method = "clearClientLevel", at = @At("HEAD"))
    private void fifteen_key_ensemble$clearClientLevel(Screen screen, CallbackInfo ci) {
        fifteen_key_ensemble$levelUnload();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"))
    private void fifteen_key_ensemble$disconnect(Screen screen, boolean keepResourcePacks, CallbackInfo ci) {
        fifteen_key_ensemble$levelUnload();
        PlaybackClient.onLoggingOut();
    }

    @Unique
    private void fifteen_key_ensemble$levelUnload() {
        if (level != null) {
            PlaybackClient.onLevelUnload();
        }
    }
}
