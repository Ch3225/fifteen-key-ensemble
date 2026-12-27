package io.github.ch3225.fifteenkey.mixin.client;

import io.github.ch3225.fifteenkey.play.client.PlaybackClientEvents;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 Forge 的 RenderTickEvent（START）：每帧渲染前推一次播放进度。 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void fifteen_key_ensemble$renderStart(float partialTicks, long nanoTime, boolean renderLevel, CallbackInfo ci) {
        PlaybackClientEvents.onRenderStart();
    }
}
