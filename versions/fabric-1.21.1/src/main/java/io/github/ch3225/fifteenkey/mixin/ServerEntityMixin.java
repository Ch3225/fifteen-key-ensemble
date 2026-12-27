package io.github.ch3225.fifteenkey.mixin;

import io.github.ch3225.fifteenkey.play.PlaybackServer;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 对应 NeoForge 的 PlayerEvent.StartTracking：要在实体的生成数据包发出之后（Fabric API 的同类事件在发出之前，
 * 客户端收到播放消息时还没有这个实体）。
 */
@Mixin(ServerEntity.class)
public class ServerEntityMixin {
    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "addPairing", at = @At("TAIL"))
    private void fifteen_key_ensemble$startTracking(ServerPlayer player, CallbackInfo ci) {
        PlaybackServer.onStartTracking(player, entity);
    }
}
