package io.github.ch3225.fifteenkey.mixin;

import io.github.ch3225.fifteenkey.play.PlaybackServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 对应 NeoForge 的 ChunkWatchEvent.Sent（它也是在这个方法里、区块数据发出之后发事件）。 */
@Mixin(PlayerChunkSender.class)
public class PlayerChunkSenderMixin {
    @Inject(method = "sendChunk", at = @At("TAIL"))
    private static void fifteen_key_ensemble$chunkSent(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                                           CallbackInfo ci) {
        PlaybackServer.onChunkSent(connection.player, level, chunk.getPos());
    }
}
