package io.github.ch3225.fifteenkey.mixin;

import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 Forge 的 ChunkWatchEvent.Watch（Forge 也是在这个方法里发事件）。 */
@Mixin(ChunkMap.class)
public class ChunkMapMixin {
    @Inject(method = "playerLoadedChunk", at = @At("TAIL"))
    private void fifteen_key_ensemble$chunkSent(ServerPlayer player, MutableObject<ClientboundLevelChunkWithLightPacket> packet,
                                    LevelChunk chunk, CallbackInfo ci) {
        if (chunk.getLevel() instanceof ServerLevel level) {
            Platform.fireChunkWatch(player, level, chunk.getPos());
        }
    }
}
