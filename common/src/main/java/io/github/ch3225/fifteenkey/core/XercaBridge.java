package io.github.ch3225.fifteenkey.core;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 通过反射对接原 Music Maker Mod（xercamusic）的乐器界面。
 *
 * <p>只用到原 mod 自身、在所有支持版本中名称和签名都不变的成员：
 * 私有方法 playSound(MidiData)/stopSound(int)，字段 player/instrument/blockInsPos，
 * 以及包内构造函数 GuiInstrument(Player, IItemInstrument, Component, BlockPos)。
 * 原 mod 自己的成员名在发布版里不会被混淆，所以无需映射。</p>
 */
public final class XercaBridge implements FifteenKeyboard.Sound {
    public static final String SCREEN_CLASS = "xerca.xercamusic.client.GuiInstrument";
    private static final String MIDI_DATA = "xerca.xercamusic.client.MidiHandler$MidiData";
    private static final String INSTRUMENT_INTERFACE = "xerca.xercamusic.common.item.IItemInstrument";

    /** 打开乐器时用不用十五键模式：默认用；切回普通模式后记住（整个游戏运行期间有效）。 */
    public static boolean fifteenKeyMode = true;

    private static volatile boolean broken;

    private final Object screen;
    private final Method playSound;
    /** Music Maker 的 MidiHandler.MidiData(按键编号, 音量)：它自己接 MIDI 键盘时也这样带上力度。 */
    private final Constructor<?> midiData;
    private final Method stopSound;
    private final Object player;
    private final Object instrument;
    private final Object blockPos;
    private final int minOctave;
    private final int maxOctave;

    private XercaBridge(Object screen) throws ReflectiveOperationException {
        this.screen = screen;
        Class<?> cls = screen.getClass();
        Class<?> data = Class.forName(MIDI_DATA, false, cls.getClassLoader());
        midiData = data.getDeclaredConstructor(int.class, float.class);
        midiData.setAccessible(true);
        playSound = cls.getDeclaredMethod("playSound", data);
        stopSound = cls.getDeclaredMethod("stopSound", int.class);
        playSound.setAccessible(true);
        stopSound.setAccessible(true);
        player = field(cls, "player").get(screen);
        instrument = field(cls, "instrument").get(screen);
        blockPos = field(cls, "blockInsPos").get(screen);
        Class<?> insInterface = Class.forName(INSTRUMENT_INTERFACE, false, cls.getClassLoader());
        minOctave = (Integer) insInterface.getMethod("getMinOctave").invoke(instrument);
        maxOctave = (Integer) insInterface.getMethod("getMaxOctave").invoke(instrument);
    }

    private static Field field(Class<?> cls, String name) throws NoSuchFieldException {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    public static boolean isInstrumentScreen(Object screen) {
        return !broken && screen != null && SCREEN_CLASS.equals(screen.getClass().getName());
    }

    /** 对接失败（原 mod 改了内部实现）时返回 null，并在本次游戏中停用十五键模式。 */
    public static XercaBridge create(Object screen) {
        try {
            return new XercaBridge(screen);
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            System.err.println("[fifteen_key_ensemble] Cannot hook into Music Maker Mod instrument screen, 15-key mode disabled: " + e);
            return null;
        }
    }

    public Object originalScreen() {
        return screen;
    }

    /** 原界面的乐器物品（手持的乐器，或乐器方块对应的物品）。 */
    public Object instrument() {
        return instrument;
    }

    public int minOctave() {
        return minOctave;
    }

    public int maxOctave() {
        return maxOctave;
    }

    @Override
    public void play(int noteId, float volume) {
        try {
            playSound.invoke(screen, midiData.newInstance(noteId, volume));
        } catch (ReflectiveOperationException e) {
            System.err.println("[fifteen_key_ensemble] playSound failed: " + e);
        }
    }

    @Override
    public void stop(int noteId) {
        try {
            stopSound.invoke(screen, noteId);
        } catch (ReflectiveOperationException e) {
            System.err.println("[fifteen_key_ensemble] stopSound failed: " + e);
        }
    }

    /** 用同一件乐器新建一个原版乐器界面（切回普通模式时用）。title 传原界面的标题即可。 */
    public Object newNormalScreen(Object title) {
        try {
            for (Constructor<?> c : screen.getClass().getDeclaredConstructors()) {
                if (c.getParameterCount() == 4) {
                    c.setAccessible(true);
                    return c.newInstance(player, instrument, title, blockPos);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.err.println("[fifteen_key_ensemble] Cannot reopen instrument screen: " + e);
        }
        return null;
    }
}
