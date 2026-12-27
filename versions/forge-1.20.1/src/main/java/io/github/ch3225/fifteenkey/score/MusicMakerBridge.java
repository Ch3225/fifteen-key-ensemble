package io.github.ch3225.fifteenkey.score;

import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 服务端读取 Music Maker 原版乐谱音符的唯一入口（反射；Music Maker 的类名、方法名、字段名运行时不混淆）。
 *
 * <p>用到的接口（Music Maker 1.20.1-1.2.0）：
 * <ul>
 *   <li>{@code xerca.xercamusic.common.MusicManager.getMusicData(UUID id, int ver, MinecraftServer server)}：
 *       静态方法，从主世界的 SavedData "music_map" 取数据；存的版本 ≥ ver 时返回 MusicData，否则（没有或太旧）返回 null。</li>
 *   <li>{@code MusicManager.MusicData}（record）的 {@code notes()}：{@code List<NoteEvent>}。</li>
 *   <li>{@code NoteEvent} 的公开字段 {@code byte note; short time; byte volume; byte length}。</li>
 * </ul>
 * 只在服务端线程调用。</p>
 */
public final class MusicMakerBridge {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String MANAGER_CLASS = "xerca.xercamusic.common.MusicManager";

    /** 反射接口对不上：之后不再尝试。 */
    private static volatile boolean broken;
    private static Method getMusicData;

    /** 桥接本身坏了（Music Maker 接口对不上）。 */
    public static final class BrokenException extends Exception {
        BrokenException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private MusicMakerBridge() {
    }

    public static boolean isBroken() {
        return broken;
    }

    private static synchronized Method init() throws BrokenException {
        if (broken) {
            throw new BrokenException("Music Maker bridge is disabled", null);
        }
        if (getMusicData == null) {
            try {
                Class<?> cls = Class.forName(MANAGER_CLASS, true, MusicMakerBridge.class.getClassLoader());
                getMusicData = cls.getMethod("getMusicData", UUID.class, int.class, MinecraftServer.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                throw fail(e);
            }
        }
        return getMusicData;
    }

    private static BrokenException fail(Throwable e) {
        if (!broken) {
            broken = true;
            LOGGER.error("Cannot access Music Maker sheet data on the server; scores will not be stored", e);
        }
        return new BrokenException("Music Maker bridge failed", e);
    }

    /**
     * 读一张原版乐谱的音符。
     *
     * @return 音符（MIDI 音高、格、格数、音量）；服务端没有这张乐谱（或版本太旧）时返回 null
     * @throws BrokenException 反射失败（第一次失败时记一条错误日志，之后直接抛出）
     */
    public static List<SheetNote> loadNotes(UUID id, int version, MinecraftServer server) throws BrokenException {
        Method m = init();
        try {
            Object data = m.invoke(null, id, version, server);
            if (data == null) {
                return null;
            }
            Method notesMethod = data.getClass().getMethod("notes");
            notesMethod.setAccessible(true);
            List<?> events = (List<?>) notesMethod.invoke(data);
            List<SheetNote> out = new ArrayList<>(events == null ? 0 : events.size());
            if (events == null) {
                return out;
            }
            Field note = null;
            Field time = null;
            Field length = null;
            Field volume = null;
            for (Object e : events) {
                if (note == null) {
                    Class<?> c = e.getClass();
                    note = c.getField("note");
                    time = c.getField("time");
                    length = c.getField("length");
                    volume = c.getField("volume");
                }
                int t = ((Number) time.get(e)).intValue();
                int l = ((Number) length.get(e)).intValue();
                if (t < 0 || l < 1) {
                    continue; // SheetNote 不接受这样的音：跳过这个音
                }
                int p = ((Number) note.get(e)).intValue();
                int v = ((Number) volume.get(e)).intValue();
                out.add(new SheetNote(p, t, l, v));
            }
            return out;
        } catch (InvocationTargetException e) {
            // Music Maker 自己抛的异常：不算桥接坏了，交给调用方按这张乐谱处理
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new IllegalStateException("Music Maker failed to load sheet " + id, cause);
        } catch (ReflectiveOperationException | ClassCastException | LinkageError e) {
            throw fail(e);
        }
    }
}
