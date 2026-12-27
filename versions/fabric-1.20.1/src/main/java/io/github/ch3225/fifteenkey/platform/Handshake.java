package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * 登录阶段的协议版本握手（服务端一侧；客户端一侧在 {@link ClientNet}）。对应 Forge 版 SimpleChannel 的版本检查：
 * 客户端没装本 mod、或协议版本不同，都给出提示并断开。
 */
public final class Handshake {
    static final ResourceLocation CHANNEL = new ResourceLocation(KeyboardTheme.MOD_ID, "version");
    /**
     * 断线提示走语言键，玩家看到的是自己的语言。对方没装本 mod（或装的是还没有这个键的旧版）时语言文件里查不到，
     * 所以带一句英文后备。
     */
    private static final Component CLIENT_MISSING = Component.translatableWithFallback(
            "fifteen_key_ensemble.disconnect.client_missing",
            "This server requires Fifteen-Key Ensemble (fifteen_key_ensemble), and this game does not have it.");

    private Handshake() {
    }

    public static void register() {
        ServerLoginConnectionEvents.QUERY_START.register((handler, server, sender, synchronizer) -> {
            FriendlyByteBuf buf = PacketByteBufs.create();
            buf.writeUtf(Net.protocol);
            sender.sendPacket(CHANNEL, buf);
        });
        ServerLoginNetworking.registerGlobalReceiver(CHANNEL, (server, handler, understood, buf, synchronizer, sender) -> {
            if (!understood) {
                handler.disconnect(CLIENT_MISSING);
                return;
            }
            String client = buf.readUtf(64);
            if (!Net.protocol.equals(client)) {
                handler.disconnect(mismatch(Net.protocol, client));
            }
        });
    }

    static Component mismatch(String server, String client) {
        return Component.translatableWithFallback("fifteen_key_ensemble.disconnect.mismatch",
                "Fifteen-Key Ensemble versions differ: server protocol %s, client protocol %s. Please use the same version.", server, client);
    }
}
