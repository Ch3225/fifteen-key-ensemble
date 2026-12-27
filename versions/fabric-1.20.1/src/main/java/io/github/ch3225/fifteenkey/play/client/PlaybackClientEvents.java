package io.github.ch3225.fifteenkey.play.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

/**
 * {@link PlaybackClient} 的事件挂接（仅客户端；Forge 工程里有同名实现）。
 * 渲染帧开始、客户端换世界 / 离开世界两处 Fabric API 没有事件，由客户端 mixin 调进来。
 */
public final class PlaybackClientEvents {
    private PlaybackClientEvents() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> PlaybackClient.update());
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> PlaybackClient.onChunkUnload(chunk.getPos()));
    }

    /** 每个渲染帧开始时。 */
    public static void onRenderStart() {
        PlaybackClient.update();
    }

    /** 当前的客户端世界就要被换掉或丢掉时。 */
    public static void onLevelUnload() {
        if (Minecraft.getInstance().level != null) {
            PlaybackClient.stopAll();
        }
    }

    /** 离开服务器（清掉缓存）。 */
    public static void onLoggingOut() {
        PlaybackClient.onLoggingOut();
    }
}
