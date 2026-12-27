package io.github.ch3225.fifteenkey.platform;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * mod 的网络通道（两端加载）。一个通道，包体 = 消息编号 1 字节 + 消息内容，编号和内容与 Forge 版相同。
 * 客户端消息在客户端主线程处理（接收端在 {@link ClientNet}，专用服务器上不加载），服务端消息在服务端线程处理。
 * 读缓冲区都在网络线程上做完再切线程。Forge 工程里有同名同签名的实现。
 */
public final class Net {
    private record Out<T>(int number, BiConsumer<T, FriendlyByteBuf> encoder) {
        void write(FriendlyByteBuf buf, Object msg) {
            @SuppressWarnings("unchecked")
            T typed = (T) msg;
            buf.writeByte(number);
            encoder.accept(typed, buf);
        }
    }

    private static final Map<Class<?>, Out<?>> ENCODERS = new HashMap<>();
    /** 编号 → 解码出一个待在目标线程执行的任务。 */
    private static final Map<Integer, Function<FriendlyByteBuf, Runnable>> CLIENTBOUND = new HashMap<>();
    private static final Map<Integer, Function<FriendlyByteBuf, Consumer<ServerPlayer>>> SERVERBOUND = new HashMap<>();
    private static ResourceLocation channel;
    static String protocol;
    /** 客户端的发送方法，由 {@link ClientNet} 装上。 */
    static @Nullable Consumer<FriendlyByteBuf> toServer;

    private Net() {
    }

    public static void create(ResourceLocation id, String protocolVersion) {
        channel = id;
        protocol = protocolVersion;
        ServerPlayNetworking.registerGlobalReceiver(id, (server, player, handler, buf, sender) -> {
            Function<FriendlyByteBuf, Consumer<ServerPlayer>> decoder = SERVERBOUND.get((int) buf.readByte());
            if (decoder != null) {
                Consumer<ServerPlayer> task = decoder.apply(buf);
                server.execute(() -> task.accept(player));
            }
        });
    }

    static ResourceLocation channel() {
        return channel;
    }

    static @Nullable Runnable decodeClientbound(FriendlyByteBuf buf) {
        Function<FriendlyByteBuf, Runnable> decoder = CLIENTBOUND.get((int) buf.readByte());
        return decoder == null ? null : decoder.apply(buf);
    }

    /** S→C 消息。 */
    public static <T> void clientbound(int number, Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                       Function<FriendlyByteBuf, T> decoder, Consumer<T> handler) {
        ENCODERS.put(type, new Out<>(number, encoder));
        CLIENTBOUND.put(number, buf -> {
            T msg = decoder.apply(buf);
            return () -> handler.accept(msg);
        });
    }

    /** C→S 消息。 */
    public static <T> void serverbound(int number, Class<T> type, BiConsumer<T, FriendlyByteBuf> encoder,
                                       Function<FriendlyByteBuf, T> decoder, BiConsumer<ServerPlayer, T> handler) {
        ENCODERS.put(type, new Out<>(number, encoder));
        SERVERBOUND.put(number, buf -> {
            T msg = decoder.apply(buf);
            return player -> handler.accept(player, msg);
        });
    }

    private static @Nullable FriendlyByteBuf encode(Object msg) {
        Out<?> out = ENCODERS.get(msg.getClass());
        if (channel == null || out == null) {
            return null;
        }
        FriendlyByteBuf buf = PacketByteBufs.create();
        out.write(buf, msg);
        return buf;
    }

    public static void sendToPlayer(ServerPlayer player, Object msg) {
        FriendlyByteBuf buf = encode(msg);
        if (buf != null) {
            ServerPlayNetworking.send(player, channel, buf);
        }
    }

    /** 发给正在跟踪这个实体的玩家，实体自己是玩家时也发给它。 */
    public static void sendToTracking(Entity entity, Object msg) {
        Set<ServerPlayer> players = new LinkedHashSet<>(PlayerLookup.tracking(entity));
        if (entity instanceof ServerPlayer self) {
            players.add(self);
        }
        for (ServerPlayer player : players) {
            sendToPlayer(player, msg);
        }
    }

    public static void sendToServer(Object msg) {
        FriendlyByteBuf buf = encode(msg);
        if (buf != null && toServer != null) {
            toServer.accept(buf);
        }
    }
}
