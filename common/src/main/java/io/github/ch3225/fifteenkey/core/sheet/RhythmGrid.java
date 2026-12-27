package io.github.ch3225.fifteenkey.core.sheet;

/**
 * 节奏网格：每个四分音符占多少 slot，以及拍号。可直接构造以手动指定（覆盖自动推断）。
 * 6/8 时 slotsPerBeat 仍表示“每个四分音符的格数”。
 *
 * @param slotsPerBeat 每四分音符的格数（≥1）
 * @param timeSignature 拍号
 */
public record RhythmGrid(int slotsPerBeat, TimeSignature timeSignature) {
    public RhythmGrid {
        if (slotsPerBeat < 1) throw new IllegalArgumentException("slotsPerBeat < 1");
        if (timeSignature == null) throw new IllegalArgumentException("timeSignature == null");
    }

    /** slot 位置换算为最近的十六分位置（四舍五入，.5 向上）。 */
    public int toSixteenths(int slot) {
        return (int) Math.round(slot * 4.0 / slotsPerBeat);
    }

    /** 十六分位置换算回 slot（可能非整数），供播放光标等使用。 */
    public double toSlots(int sixteenths) {
        return sixteenths * slotsPerBeat / 4.0;
    }
}
