package io.github.ch3225.fifteenkey.platform;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;

import java.util.function.Consumer;

/** 仅客户端的加载器相关挂接。Forge 工程里有同名同签名的实现。 */
public final class ClientPlatform {
    private ClientPlatform() {
    }

    public static void onClientTickEnd(Runnable task) {
        ClientTickEvents.END_CLIENT_TICK.register(client -> task.run());
    }

    /** 开始听“有声音要放”；返回的 Runnable 用来停止听。 */
    public static Runnable watchSounds(Consumer<SoundInstance> listener) {
        SoundEventListener handler = (sound, events) -> listener.accept(sound);
        Minecraft.getInstance().getSoundManager().addListener(handler);
        return () -> Minecraft.getInstance().getSoundManager().removeListener(handler);
    }
}
