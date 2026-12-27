package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 通过反射向原 Music Maker Mod 取乐谱的音符数据。
 *
 * <p>原 mod 客户端有缓存（MusicManagerClient），没有时会向服务端请求。我们每个版本只请求一次，
 * 之后每帧查询缓存，数据到了就转换成 {@link SheetData}。只在渲染线程调用。</p>
 */
public final class XercaSheets {
    private static final String CLIENT_CLASS = "xerca.xercamusic.client.MusicManagerClient";

    private XercaSheets() {
    }

    /** 已经发过请求的乐谱（id → 版本），避免每帧都向服务端发包。 */
    private static final Map<UUID, Integer> REQUESTED = new HashMap<>();
    /** 已经转换好的数据（id → 数据）。 */
    private static final Map<UUID, SheetData> LOADED = new HashMap<>();
    private static final Map<UUID, Integer> LOADED_VERSION = new HashMap<>();
    /** 数据拿到了但转换失败的乐谱（id → 失败时的版本）；只影响这一张，不影响别的乐谱。 */
    private static final Map<UUID, Integer> FAILED = new HashMap<>();

    /** 原 mod 的接口对不上（类、方法或字段找不到）：整个乐谱显示功能停用。 */
    private static volatile boolean broken;
    private static Method checkAndRun;
    private static Map<?, ?> musicMap;

    private static boolean init(ClassLoader loader) {
        if (broken) {
            return false;
        }
        if (checkAndRun != null) {
            return true;
        }
        try {
            Class<?> cls = Class.forName(CLIENT_CLASS, true, loader);
            Method m = cls.getMethod("checkMusicDataAndRun", UUID.class, int.class, Runnable.class);
            Field map = cls.getDeclaredField("MUSIC_MAP");
            map.setAccessible(true);
            musicMap = (Map<?, ?>) map.get(null);
            checkAndRun = m;
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            System.err.println("[fifteen_key_ensemble] Cannot access Music Maker sheet data, sheet view disabled: " + e);
            return false;
        }
    }

    /**
     * 取一张乐谱的音符；数据还没到时返回 null（第一次调用会向服务端请求）。
     *
     * @param loader 原 mod 的类加载器（用乐器界面对象的 getClass().getClassLoader()）
     */
    public static SheetData get(SheetRef ref, ClassLoader loader) {
        if (ref == null || failed(ref) || !init(loader)) {
            return null;
        }
        SheetData cached = LOADED.get(ref.id());
        Integer cachedVer = LOADED_VERSION.get(ref.id());
        if (cached != null && cachedVer != null && cachedVer >= ref.version()) {
            return cached;
        }
        Object data;
        try {
            // 每个版本只请求一次：缓存里够新时原 mod 什么都不做，否则向服务端要
            Integer asked = REQUESTED.get(ref.id());
            if (asked == null || asked < ref.version()) {
                REQUESTED.put(ref.id(), ref.version());
                checkAndRun.invoke(null, ref.id(), ref.version(), (Runnable) () -> { });
            }
            data = cachedRecord(ref);
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            System.err.println("[fifteen_key_ensemble] Reading sheet data failed, sheet view disabled: " + e);
            return null;
        }
        if (data == null) {
            return null;
        }
        try {
            SheetData sheet = convert(data, ref);
            LOADED.put(ref.id(), sheet);
            LOADED_VERSION.put(ref.id(), ref.version());
            return sheet;
        } catch (ReflectiveOperationException | RuntimeException e) {
            FAILED.put(ref.id(), ref.version());
            System.err.println("[fifteen_key_ensemble] Cannot convert sheet " + ref.id() + ": " + e);
            return null;
        }
    }

    /** 直接读缓存里的数据（不触发请求）；没有或版本不够新时返回 null。 */
    private static Object cachedRecord(SheetRef ref) throws ReflectiveOperationException {
        Object data = musicMap.get(ref.id());
        if (data == null) {
            return null;
        }
        Method version = data.getClass().getMethod("version");
        version.setAccessible(true);
        int ver = (Integer) version.invoke(data);
        return ver >= ref.version() ? data : null;
    }

    private static SheetData convert(Object musicData, SheetRef ref) throws ReflectiveOperationException {
        Method notesMethod = musicData.getClass().getMethod("notes");
        notesMethod.setAccessible(true);
        List<?> events = (List<?>) notesMethod.invoke(musicData);
        List<SheetNote> notes = new ArrayList<>(events.size());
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
            int p = ((Number) note.get(e)).intValue();     // 就是 MIDI 音高（21..116）
            int t = ((Number) time.get(e)).intValue();
            int l = ((Number) length.get(e)).intValue();   // 原 mod 里是有符号 byte，最大 127
            int v = ((Number) volume.get(e)).intValue();
            if (t < 0) {
                continue; // 坏数据：跳过这个音，不让整张乐谱失败
            }
            notes.add(new SheetNote(p, t, Math.max(1, l), v));
        }
        return new SheetData(notes, ref.bps(), ref.highlightInterval());
    }

    /**
     * 这张乐谱读不出来：原 mod 的接口对不上，或这张乐谱的数据转换失败。
     * 返回 false 且 {@link #get} 返回 null 时，表示还在等服务端的数据。
     */
    public static boolean failed(SheetRef ref) {
        if (broken) {
            return true;
        }
        Integer v = FAILED.get(ref.id());
        return v != null && v >= ref.version();
    }
}
