package io.github.ch3225.fifteenkey.mixin.client;

import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 NeoForge 的 RenderFrameEvent.Pre：每帧渲染前推一次播放进度。 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void fifteen_key_ensemble$renderStart(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        PlaybackClient.update();
    }
}
