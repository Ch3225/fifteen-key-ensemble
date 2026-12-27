package io.github.ch3225.fifteenkey.mm.client;

import com.mojang.logging.LogUtils;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import xerca.xercamusic.client.ModClient;
import xerca.xercamusic.client.NoteSound;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 指定音量类别的 {@code ModClient.playNote}（仅客户端，主线程）。
 *
 * <p>Music Maker 1.21.1 的两个版本里，这个方法最后一个参数（长度，tick）的类型不同：1.2.1 是 {@code byte}，
 * 2.0.0 是 {@code int}。直接调用会把编译时的那一种写死，换另一版就是 NoSuchMethodError，所以第一次用时按实际存在的绑定。
 * 本 mod 用到的其它 Music Maker 成员两版相同，照常直接调用。</p>
 */
public final class MusicMakerSounds {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 不定长：响到 {@link NoteSound#stopSound()} 或采样结束。 */
    private static final byte UNLIMITED = -1;
    private static final MethodHandle PLAY = find();

    private MusicMakerSounds() {
    }

    private static @Nullable MethodHandle find() {
        for (Class<?> length : new Class<?>[]{int.class, byte.class}) {
            try {
                return MethodHandles.publicLookup()
                        .findStatic(ModClient.class, "playNote", type(length))
                        .asType(type(byte.class));
            } catch (NoSuchMethodException e) {
                // 这一版没有这种写法，试下一种
            } catch (IllegalAccessException e) {
                LOGGER.error("Cannot access Music Maker's playNote", e);
                return null;
            }
        }
        LOGGER.error("Music Maker's playNote has an unknown signature; music boxes will be silent");
        return null;
    }

    private static MethodType type(Class<?> length) {
        return MethodType.methodType(NoteSound.class, SoundEvent.class, double.class, double.class, double.class,
                SoundSource.class, float.class, float.class, length);
    }

    /** 在一点起音，不定长；Music Maker 的接口对不上时什么都不放，返回 null（启动后只记一条日志）。 */
    public static @Nullable NoteSound play(SoundEvent sound, double x, double y, double z,
                                           SoundSource category, float volume, float pitch) {
        if (PLAY == null) {
            return null;
        }
        try {
            return (NoteSound) PLAY.invokeExact(sound, x, y, z, category, volume, pitch, UNLIMITED);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e); // playNote 没有声明受检异常
        }
    }
}
