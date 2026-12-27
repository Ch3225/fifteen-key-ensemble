package io.github.ch3225.fifteenkey.platform;

import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

import java.util.concurrent.CompletableFuture;

/** 仅客户端：网络接收端和握手的客户端一侧。要在通用初始化（{@link Net#create}）之后调用。 */
public final class ClientNet {
    /** 本次连接里服务器有没有问过我们的协议版本（没问 = 服务器没装本 mod）。 */
    private static volatile boolean serverAsked;

    private ClientNet() {
    }

    public static void register() {
        Net.toServer = buf -> ClientPlayNetworking.send(Net.channel(), buf);
        ClientPlayNetworking.registerGlobalReceiver(Net.channel(), (client, handler, buf, sender) -> {
            Runnable task = Net.decodeClientbound(buf);
            if (task != null) {
                client.execute(task);
            }
        });
        ClientLoginConnectionEvents.INIT.register((handler, client) -> serverAsked = false);
        ClientLoginNetworking.registerGlobalReceiver(Handshake.CHANNEL, (client, handler, buf, listenerAdder) -> {
            serverAsked = true;
            FriendlyByteBuf response = PacketByteBufs.create();
            response.writeUtf(Net.protocol);
            return CompletableFuture.completedFuture(response);
        });
        // Forge 版连不上没装本 mod 的服务器，这里照做
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (!serverAsked) {
                handler.getConnection().disconnect(
                        Component.translatable("fifteen_key_ensemble.disconnect.server_missing"));
            }
        });
    }
}
