package io.github.ch3225.fifteenkey.platform;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;

import java.util.function.Consumer;

/** 仅客户端的加载器相关挂接。Fabric 工程里有同名同签名的实现。 */
public final class ClientPlatform {
    private ClientPlatform() {
    }

    public static void onClientTickEnd(Runnable task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, e -> {
            if (e.phase == TickEvent.Phase.END) {
                task.run();
            }
        });
    }

    /** 开始听“有声音要放”；返回的 Runnable 用来停止听。 */
    public static Runnable watchSounds(Consumer<SoundInstance> listener) {
        Consumer<PlaySoundEvent> handler = e -> listener.accept(e.getSound());
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlaySoundEvent.class, handler);
        return () -> MinecraftForge.EVENT_BUS.unregister(handler);
    }
}
