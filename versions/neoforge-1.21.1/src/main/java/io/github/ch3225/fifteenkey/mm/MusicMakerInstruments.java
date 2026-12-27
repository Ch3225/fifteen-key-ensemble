package io.github.ch3225.fifteenkey.mm;

import io.github.ch3225.fifteenkey.core.editor.EditorHost;
import net.minecraft.world.item.Item;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Music Maker 的乐器表（两端都可用，不引用客户端类）。
 *
 * <p>编号 = {@code xerca.xercamusic.common.item.Items.INSTRUMENTS} 的下标：原版乐谱的 {@code prevIns}、
 * Music Maker 乐谱编辑器的预览乐器、物品提示里的乐器名都按这个下标取（GuiMusicSheet.playSound、
 * ItemMusicSheet.appendHoverText）。{@code Items.INSTRUMENTS} 是固定的列表（不要在 mod 构造期间读它），
 * 1.2.1 有 22 件（吉他 0 … 管风琴 21），2.0.0 在末尾加到 43 件、前 22 件不变，下标都等于各乐器的 {@code getInstrumentId()}；
 * 原版竖琴 HARP_MC（instrumentId −1）不在表里，只作没有有效预览乐器时的后备。</p>
 *
 * <p>音域：乐器的八度范围 [minOctave, maxOctave]，键号 id = 音 − 21（{@code IItemInstrument.MIN_NOTE}），
 * 八度 = id / 12，所以最低音 = 21 + 12·minOctave，最高音 = 21 + 12·(maxOctave + 1) − 1。
 * 范围外 {@code getSound} 返回 null（ItemInstrument.setSounds 只给范围内的键配声音）。</p>
 */
public final class MusicMakerInstruments {
    private MusicMakerInstruments() {
    }

    private static volatile IItemInstrument[] cache;

    /** 乐器表（第一次用时从 Music Maker 的列表复制一份）。 */
    static IItemInstrument[] table() {
        IItemInstrument[] t = cache;
        if (t == null) {
            cache = t = Items.INSTRUMENTS.toArray(new IItemInstrument[0]);
        }
        return t;
    }

    /** 乐器数；还没初始化时为 0。 */
    public static int count() {
        IItemInstrument[] t = table();
        return t == null ? 0 : t.length;
    }

    /** 该编号的乐器；无效编号返回 null。 */
    public static IItemInstrument get(int id) {
        IItemInstrument[] t = table();
        return t == null || id < 0 || id >= t.length ? null : t[id];
    }

    /**
     * 物品对应的乐器编号（乐器表下标）；不是表里的乐器（包括原版竖琴 HARP_MC）或 Music Maker 还没初始化时返回 -1。
     * 音乐盒的乐器格按这个判断能不能放、放进去演奏哪件乐器。
     */
    public static int idOf(Item item) {
        IItemInstrument[] t = table();
        if (t == null || item == null) {
            return -1;
        }
        for (int i = 0; i < t.length; i++) {
            if ((Object) t[i] == item) {
                return i;
            }
        }
        return -1;
    }

    /** 最低音（MIDI）。 */
    public static int minMidi(IItemInstrument ins) {
        return IItemInstrument.MIN_NOTE + 12 * ins.getMinOctave();
    }

    /** 最高音（MIDI，含）。 */
    public static int maxMidi(IItemInstrument ins) {
        return IItemInstrument.MIN_NOTE + 12 * (ins.getMaxOctave() + 1) - 1;
    }

    /** 该音在不在乐器音域内（同时也在 Music Maker 的键盘范围 21..116 内）。 */
    public static boolean inRange(IItemInstrument ins, int midi) {
        return midi >= Math.max(IItemInstrument.MIN_NOTE, minMidi(ins))
                && midi <= Math.min(IItemInstrument.MIN_NOTE + IItemInstrument.TOTAL_NOTES - 1, maxMidi(ins));
    }

    /**
     * 全部乐器的信息（名称按当前语言翻译；在客户端调用时即玩家的语言）。
     */
    public static List<EditorHost.InstrumentInfo> list() {
        IItemInstrument[] t = table();
        if (t == null) {
            return List.of();
        }
        List<EditorHost.InstrumentInfo> out = new ArrayList<>(t.length);
        for (int i = 0; i < t.length; i++) {
            IItemInstrument ins = t[i];
            String name = ins instanceof Item item ? item.getDescription().getString() : "#" + i;
            out.add(new EditorHost.InstrumentInfo(i, name, minMidi(ins), maxMidi(ins)));
        }
        return List.copyOf(out);
    }
}
