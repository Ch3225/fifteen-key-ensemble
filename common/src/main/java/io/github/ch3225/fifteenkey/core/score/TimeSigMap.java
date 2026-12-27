package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.TimeSignature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 拍号表：在整小节号（从 0 起）处更换拍号。空表视为全曲 4/4；否则第一项必须在第 0 小节。
 * 分子 1..64，分母为 1..64 的 2 的幂。不可变；构造时校验，非法抛 {@link IllegalArgumentException}。
 *
 * <h2>弱起小节（anacrusis）</h2>
 * 乐谱可以有一个弱起小节：{@link #pickupTicks()} &gt; 0 时，tick 0 是弱起小节的起点，
 * 第一个整小节从 tick {@code pickupTicks} 开始；{@code 0 < pickupTicks <} 第一个拍号的整小节长。
 * 弱起小节使用第一个拍号（表里没有为它多出一项，也没有假的 1/4 小节）。
 *
 * <p>两套小节号，务必分清：
 * <ul>
 *   <li>{@link Change#measure()}（表里存的）= <b>整小节号</b>，第一个整小节为 0，不数弱起小节；</li>
 *   <li>本类所有方法的 {@code bar} / 返回的小节序号 = <b>小节序号</b>：有弱起时弱起小节 = 0、第一个整小节 = 1
 *       （与乐谱上印的小节号一致）；没有弱起时与整小节号相同（第一个小节 = 0）。
 *       记谱层（{@code NotatedMeasure.index}）、排版和编辑器用的都是小节序号。</li>
 * </ul>
 * 所以"tick ↔ 小节"的换算只有这一个来源：{@link #measureStartTick}、{@link #measureAt}、{@link #barTicks}、
 * {@link #metricStartTick}。
 *
 * <p>拍子强弱（记谱拆分、符杠）看的是"小节内相对位置"，弱起小节靠右对齐：它的最后一个 tick 就是整小节的最后一个 tick，
 * 所以相对位置从 {@code metricStartTick(0) = pickupTicks - 整小节长}（负数）起算，而不是从 0 起算。
 */
public final class TimeSigMap {
    /** 从第 measure 个整小节起使用 num/den 拍（measure 是整小节号，见类说明）。 */
    public record Change(int measure, int num, int den) {
        /** 一小节的 tick 数。 */
        public int measureTicks() {
            return num * 4 * Score.PPQ / den;
        }
    }

    /** 全曲 4/4，没有弱起。 */
    public static final TimeSigMap COMMON = new TimeSigMap(List.of());

    private final List<Change> changes;
    private final int pickup;
    /** 有弱起时 1（小节序号 = 整小节号 + 1），否则 0。 */
    private final int shift;
    /** 各拍号段第一个整小节的起点 tick（第 0 项 = pickup）。 */
    private final int[] startTicks;

    public TimeSigMap(List<Change> changes) {
        this(changes, 0);
    }

    /**
     * @param pickupTicks 弱起小节长度（tick）；0 = 没有；必须小于第一个拍号的整小节长
     */
    public TimeSigMap(List<Change> changes, int pickupTicks) {
        List<Change> cs = new ArrayList<>(changes);
        cs.sort(Comparator.comparingInt(Change::measure));
        if (cs.isEmpty()) cs.add(new Change(0, 4, 4));
        if (cs.get(0).measure() != 0) {
            throw new IllegalArgumentException("first time signature must be at measure 0, got " + cs.get(0).measure());
        }
        for (int i = 0; i < cs.size(); i++) {
            Change c = cs.get(i);
            if (c.num() < 1 || c.num() > 64) throw new IllegalArgumentException("bad numerator " + c.num());
            int d = c.den();
            if (d < 1 || d > 64 || (d & (d - 1)) != 0) throw new IllegalArgumentException("bad denominator " + d);
            if (i > 0 && c.measure() == cs.get(i - 1).measure()) {
                throw new IllegalArgumentException("two time signatures at measure " + c.measure());
            }
        }
        if (pickupTicks < 0 || (pickupTicks > 0 && pickupTicks >= cs.get(0).measureTicks())) {
            throw new IllegalArgumentException("pickup must be in [0, " + cs.get(0).measureTicks() + "): " + pickupTicks);
        }
        this.changes = List.copyOf(cs);
        this.pickup = pickupTicks;
        this.shift = pickupTicks > 0 ? 1 : 0;
        this.startTicks = new int[cs.size()];
        startTicks[0] = pickupTicks;
        for (int i = 1; i < cs.size(); i++) {
            Change prev = cs.get(i - 1);
            startTicks[i] = startTicks[i - 1] + (cs.get(i).measure() - prev.measure()) * prev.measureTicks();
        }
    }

    /** 由 core.sheet 的拍号构造单一拍号表（没有弱起）。 */
    public static TimeSigMap of(TimeSignature ts) {
        return new TimeSigMap(List.of(new Change(0, ts.numerator(), ts.denominator())));
    }

    /** 同样的拍号、换一个弱起长度（0 = 去掉弱起）；不合法抛 {@link IllegalArgumentException}。 */
    public TimeSigMap withPickup(int pickupTicks) {
        return pickupTicks == pickup ? this : new TimeSigMap(changes, pickupTicks);
    }

    /** 拍号变化（按整小节号升序，首项在第 0 个整小节）。 */
    public List<Change> changes() {
        return changes;
    }

    /** 弱起小节长度（tick）；0 = 没有弱起。 */
    public int pickupTicks() {
        return pickup;
    }

    public boolean hasPickup() {
        return pickup > 0;
    }

    /** 该小节序号处使用的拍号（弱起小节用第一个拍号）。 */
    public Change changeAtMeasure(int bar) {
        return changes.get(indexForMeasure(bar - shift));
    }

    /** 该 tick 所在小节使用的拍号。 */
    public Change changeAtTick(int tick) {
        return changes.get(indexForTick(tick));
    }

    /** 该小节序号的实际长度（tick）：弱起小节 = {@link #pickupTicks()}，其余 = 拍号的整小节长。 */
    public int barTicks(int bar) {
        if (pickup > 0 && bar == 0) return pickup;
        return changeAtMeasure(bar).measureTicks();
    }

    /**
     * 小节起点 tick（小节序号；负数按第一个拍号的整小节长向前外推；有弱起时第 0 小节从 tick 0 起）。
     */
    public int measureStartTick(int bar) {
        if (pickup > 0) {
            if (bar == 0) return 0;
            if (bar < 0) return bar * changes.get(0).measureTicks();
        }
        int whole = bar - shift;
        int i = indexForMeasure(whole);
        Change c = changes.get(i);
        return startTicks[i] + (whole - c.measure()) * c.measureTicks();
    }

    /**
     * 拍子强弱用的"小节起点"：弱起小节靠右对齐，等于 {@code pickupTicks - 整小节长}（负数）；其余小节 = {@link #measureStartTick}。
     * tick 减去它得到的是"在整小节里的相对位置"，可直接用于 {@code Meter} 的各个方法。
     */
    public int metricStartTick(int bar) {
        if (pickup > 0 && bar == 0) return pickup - changes.get(0).measureTicks();
        return measureStartTick(bar);
    }

    /** tick 所在的小节序号（弱起小节内为 0；tick 为负时向前外推）。 */
    public int measureAt(int tick) {
        if (pickup > 0 && tick < pickup) {
            return tick >= 0 ? 0 : Math.floorDiv(tick, changes.get(0).measureTicks());
        }
        int i = indexForTick(tick);
        Change c = changes.get(i);
        return c.measure() + Math.floorDiv(tick - startTicks[i], c.measureTicks()) + shift;
    }

    private int indexForMeasure(int whole) {
        int idx = 0;
        for (int i = 1; i < changes.size(); i++) {
            if (changes.get(i).measure() <= whole) idx = i;
            else break;
        }
        return idx;
    }

    private int indexForTick(int tick) {
        int idx = 0;
        for (int i = 1; i < startTicks.length; i++) {
            if (startTicks[i] <= tick) idx = i;
            else break;
        }
        return idx;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof TimeSigMap t && changes.equals(t.changes) && pickup == t.pickup;
    }

    @Override
    public int hashCode() {
        return changes.hashCode() * 31 + pickup;
    }

    @Override
    public String toString() {
        return "TimeSigMap" + changes + (pickup > 0 ? " pickup=" + pickup : "");
    }
}
