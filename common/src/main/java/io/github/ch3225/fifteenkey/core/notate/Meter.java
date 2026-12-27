package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.ArrayList;
import java.util.List;

/**
 * 拍号的拍子结构（小节内 tick 从 0 起，PPQ = 480）。用于时值拆分、休止符写法和符杠分组。
 *
 * <h2>拍的划分（unit = 一个分母音符的 tick 数）</h2>
 * <ul>
 *   <li>复拍子：分子能被 3 整除，且分母 ≥ 8，或分母 ≤ 4 且分子 &gt; 3（3/8、6/8、9/8、12/8、6/4……）：
 *       每拍 = 3 个 unit（附点音符），拍内细分 = unit（三分）。</li>
 *   <li>分母 ≥ 8 的其他拍号（2/8、5/8、7/8、11/8……）：按 2 个 unit 一组，分子为奇数时最后一组为 3
 *       （5/8 = 2+3，7/8 = 2+2+3）；拍内细分 = unit。分子为 1 时整小节一拍，细分 = unit/2。</li>
 *   <li>其余（2/4、3/4、4/4、5/4、2/2……）：单拍子，每拍 = unit，拍内细分 = unit/2（二分）。</li>
 * </ul>
 * <h2>主分割（小节中部）</h2>
 * 拍数为偶数且 ≥ 4 时在正中（4/4 第 3 拍前，12/8 第 3 拍前）；拍数为奇数且 ≥ 5 时在第 ⌈n/2⌉ 拍之后
 * （5/4 = 3+2，7/4 = 4+3）；拍数 ≤ 3 时没有。
 * <h2>节拍强度 {@link #strength}</h2>
 * 小节起点 1000 &gt; 主分割 900 &gt; 拍点 800 &gt; 拍内细分点 700 &gt; 细分的 1/2 处 600 &gt; 1/4 处 500 ……，
 * 不在任何二分网格上的位置为 0。拆分时优先在强的位置切开。
 */
public final class Meter {
    /** 小节起点的强度。 */
    public static final int DOWNBEAT = 1000;
    /** 主分割的强度。 */
    public static final int MAJOR = 900;
    /** 拍点的强度。 */
    public static final int BEAT = 800;
    /** 拍内细分点的强度（再细一层减 100）。 */
    public static final int SUBDIVISION = 700;

    /**
     * 一拍（分组单位）。
     *
     * @param start       小节内起点 tick
     * @param length      长度（tick）
     * @param subdivision 拍内细分单位（二分拍为 length/2，三分拍为 length/3）
     */
    public record Beat(int start, int length, int subdivision) {
        public int end() {
            return start + length;
        }

        /** 三分拍（附点拍）。 */
        public boolean ternary() {
            return length == 3 * subdivision;
        }
    }

    private final int num;
    private final int den;
    private final int measureTicks;
    private final List<Beat> beats;
    private final List<Integer> majors;
    private final boolean simple;

    /**
     * @param num 分子 1..64
     * @param den 分母 1..64，2 的幂
     */
    public Meter(int num, int den) {
        if (num < 1 || num > 64) throw new IllegalArgumentException("bad numerator " + num);
        if (den < 1 || den > 64 || (den & (den - 1)) != 0) throw new IllegalArgumentException("bad denominator " + den);
        this.num = num;
        this.den = den;
        int unit = 4 * Score.PPQ / den;
        this.measureTicks = num * unit;
        List<Beat> bs = new ArrayList<>();
        boolean compound = num % 3 == 0 && (den >= 8 || num > 3);
        if (compound) {
            for (int i = 0; i < num / 3; i++) bs.add(new Beat(i * 3 * unit, 3 * unit, unit));
        } else if (den >= 8 && num > 1) {
            int t = 0;
            int remaining = num;
            while (remaining > 0) {
                int g = remaining == 3 ? 3 : 2;
                bs.add(new Beat(t, g * unit, unit));
                t += g * unit;
                remaining -= g;
            }
        } else {
            for (int i = 0; i < num; i++) bs.add(new Beat(i * unit, unit, unit / 2));
        }
        this.beats = List.copyOf(bs);
        int nb = bs.size();
        List<Integer> ms = new ArrayList<>();
        if (nb >= 4 && nb % 2 == 0) ms.add(bs.get(nb / 2).start());
        else if (nb >= 5) ms.add(bs.get((nb + 1) / 2).start());
        this.majors = List.copyOf(ms);
        boolean s = true;
        for (Beat b : bs) if (b.ternary()) s = false;
        this.simple = s;
    }

    /** 由拍号表的一项构造。 */
    public static Meter of(TimeSigMap.Change c) {
        return new Meter(c.num(), c.den());
    }

    /** 拍号表中第 measure 小节的拍子结构。 */
    public static Meter atMeasure(TimeSigMap ts, int measure) {
        return of(ts.changeAtMeasure(measure));
    }

    public int num() {
        return num;
    }

    public int den() {
        return den;
    }

    /** 一小节的 tick 数。 */
    public int measureTicks() {
        return measureTicks;
    }

    /** 各拍（按起点升序，铺满小节）。 */
    public List<Beat> beats() {
        return beats;
    }

    /** 主分割点（小节内 tick，可能为空）。 */
    public List<Integer> majorDivisions() {
        return majors;
    }

    /** 是否所有拍都是二分拍（单拍子）。6/8、7/8 等含三分拍的为 false。 */
    public boolean isSimple() {
        return simple;
    }

    /** 小节内 tick 所在拍的序号（越界时夹到首拍/末拍）。 */
    public int beatIndexAt(int tick) {
        for (int i = beats.size() - 1; i > 0; i--) {
            if (tick >= beats.get(i).start()) return i;
        }
        return 0;
    }

    /** 小节内 tick 所在的拍。 */
    public Beat beatAt(int tick) {
        return beats.get(beatIndexAt(tick));
    }

    /** 是否拍点（含小节起点）。 */
    public boolean isBeatStart(int tick) {
        for (Beat b : beats) if (b.start() == tick) return true;
        return false;
    }

    /** 是否主分割点。 */
    public boolean isMajor(int tick) {
        return majors.contains(tick);
    }

    /**
     * 小节内 tick 在所在拍里对齐到的最粗网格：拍点返回拍长，否则依次试 细分、细分/2、细分/4……，
     * 都不整除时返回 0。
     */
    public int alignment(int tick) {
        Beat b = beatAt(tick);
        int off = tick - b.start();
        if (off == 0) return b.length();
        int g = b.subdivision();
        while (g > 0) {
            if (off % g == 0) return g;
            if (g % 2 != 0) break;
            g /= 2;
        }
        return 0;
    }

    /** 节拍强度（见类说明）；tick 按小节长取模。 */
    public int strength(int tick) {
        int t = Math.floorMod(tick, measureTicks);
        if (t == 0) return DOWNBEAT;
        if (isMajor(t)) return MAJOR;
        Beat b = beatAt(t);
        int off = t - b.start();
        if (off == 0) return BEAT;
        int g = b.subdivision();
        int s = SUBDIVISION;
        while (g > 0) {
            if (off % g == 0) return s;
            if (g % 2 != 0) break;
            g /= 2;
            s -= 100;
        }
        return 0;
    }

    @Override
    public String toString() {
        return "Meter[" + num + "/" + den + "]";
    }
}
