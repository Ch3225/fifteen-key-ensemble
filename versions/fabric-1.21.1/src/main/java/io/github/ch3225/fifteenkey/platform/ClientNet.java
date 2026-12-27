package io.github.ch3225.fifteenkey.platform;

import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.concurrent.CompletableFuture;

/** 仅客户端：消息接收端和握手的客户端一侧。要在两端的消息注册之后调用。 */
public final class ClientNet {
    /** 本次连接里服务器有没有问过我们的协议版本（没问 = 服务器没装本 mod）。 */
    private static volatile boolean serverAsked;

    private ClientNet() {
    }

    public static void register() {
        Platform.toServer = ClientPlayNetworking::send;
        Platform.CLIENT_RECEIVERS.forEach(ClientNet::receive);
        ClientLoginConnectionEvents.INIT.register((handler, client) -> serverAsked = false);
        ClientLoginNetworking.registerGlobalReceiver(Handshake.CHANNEL, (client, handler, buf, listenerAdder) -> {
            serverAsked = true;
            FriendlyByteBuf response = PacketByteBufs.create();
            response.writeUtf(Platform.protocol);
            return CompletableFuture.completedFuture(response);
        });
        // 和 NeoForge 版一样，连不上没装本 mod 的服务器
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (!serverAsked) {
                handler.getConnection().disconnect(
                        Component.translatable("fifteen_key_ensemble.disconnect.server_missing"));
            }
        });
    }

    private static <T extends CustomPacketPayload> void receive(Platform.ClientReceiver<T> receiver) {
        // Fabric 在客户端主线程上调用
        ClientPlayNetworking.registerGlobalReceiver(receiver.type(),
                (msg, context) -> receiver.handler().accept(msg));
    }
}
