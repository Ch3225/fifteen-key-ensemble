package io.github.ch3225.fifteenkey.platform;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * mod 的网络通道（两端加载）。客户端消息的处理在客户端主线程上、经 DistExecutor 调用（专用服务器上不会执行处理体），
 * 服务端消息的处理在服务端线程上。Fabric 工程里有同名同签名的实现。
 */
public final class Net {
    private static SimpleChannel channel;

    private Net() {
    }

    public static void create(ResourceLocation id, String protocol) {
        channel = NetworkRegistry.ChannelBuilder.named(id)
                .networkProtocolVersion(() -> protocol)
                .clientAcceptedVersions(protocol::equals)
                .serverAcceptedVersions(protocol::equals)
                .simpleChannel();
    }

    /** S→C 消息。 */
    public static <T> void clientbound(int number, Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                       Function<FriendlyByteBuf, T> decoder, Consumer<T> handler) {
        channel.registerMessage(number, type, encoder, decoder, (msg, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> handler.accept(msg)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    /** C→S 消息。 */
    public static <T> void serverbound(int number, Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                       Function<FriendlyByteBuf, T> decoder, BiConsumer<ServerPlayer, T> handler) {
        channel.registerMessage(number, type, encoder, decoder, (msg, ctx) -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                ctx.get().enqueueWork(() -> handler.accept(player, msg));
            }
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    public static void sendToPlayer(ServerPlayer player, Object msg) {
        if (channel != null) {
            channel.send(PacketDistributor.PLAYER.with(() -> player), msg);
        }
    }

    /** 发给正在跟踪这个实体的玩家，实体自己是玩家时也发给它。 */
    public static void sendToTracking(Entity entity, Object msg) {
        if (channel != null) {
            channel.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), msg);
        }
    }

    public static void sendToServer(Object msg) {
        if (channel != null) {
            channel.sendToServer(msg);
        }
    }
}
