package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.ArrayList;
import java.util.List;

/**
 * 时值拆分：把一段时间 [start, end) 拆成若干个可以写成单个（附点）音符或休止符的片段。
 * 移植自 {@code core.sheet.MeasureLayout.split/noteAllowed/restAllowed}（参照 Gould《Behind Bars》），
 * 改为 tick 单位、支持三十二分/六十四分音符和任意拍号（拍子结构见 {@link Meter}）。
 *
 * <h2>通用</h2>
 * 片段首尾相接、恰好铺满 [start, end)，不跨小节线。自动拆分只用 0 或 1 个附点
 * （双附点只在事件自带的记谱提示里出现）。一段不合规则时，在内部节拍强度最高的位置切开后递归；
 * 同强度时，若段起点在拍点上取最靠后的位置，否则取最靠前的位置（让切分尽快回到拍点）。
 *
 * <h2>音符规则</h2>
 * <ul>
 *   <li>从小节起点到小节终点、长度可写成单个音符 → 一个音（3/4 附点二分、6/8 附点二分、4/4 全音符）。</li>
 *   <li>跨主分割：只允许单拍子、从小节起点开始、且主分割在正中（4/4 的附点二分）。</li>
 *   <li>从拍点开始：单拍子可延续任意可写长度（3/4 第 2 拍的二分音符）；含三分拍的拍号若跨过拍点，
 *       终点必须在拍点上（6/8 不写 0..4 个八分的二分音符，而写附点四分 + 八分）。</li>
 *   <li>不从拍点开始、不跨拍：起点在拍内细分点（4/4 的八分位置、6/8 的八分位置）上随意；
 *       更细的位置上最多跨过一个上一级网格点（十六分-附点八分可以，三十二分起的长音会被切开）。</li>
 *   <li>不从拍点开始、跨一个拍点：只限单拍子，且起止都在细分点上（“八分-四分-八分”切分）。其余一律切开。</li>
 * </ul>
 * <h2>休止规则</h2>
 * <ul>
 *   <li>整小节的空白 = 一个整小节休止（{@link Piece#wholeBarRest()} 为 true，value 记为全休止符，
 *       duration = 小节长，与拍号无关）。</li>
 *   <li>跨拍点的休止只允许正好占满半小节（主分割在正中时的 [0, 中部) 或 [中部, 末尾)：4/4 的二分休止、12/8 的附点二分休止）。</li>
 *   <li>从拍点开始、不跨拍：允许（含附点）。不从拍点开始：不得跨过拍内细分点，也不得跨过起点上一级网格点
 *       （6/8 第 2–3 个八分写成两个八分休止，4/4 十六分位置起的休止先补到八分位置）。</li>
 * </ul>
 * <h2>不在六十四分网格（30 tick）上的长度</h2>
 * 每个小节内的段先把起点、终点各自四舍五入到 30 tick 网格，按上面的规则拆分，
 * 然后把第一个片段的起点改回真实起点、最后一个片段的终点改回真实终点——不丢时间，
 * 偏差（每端 &lt; 15 tick，可长可短）由首/末片段吸收，所以这两个片段的 duration 可能与其 value 的名义时长不等。
 * 若段四舍五入后长度为 0（短于约一个六十四分），整段写成一个六十四分（duration 为真实长度）。
 * 相邻事件用同一规则取整，因此互相衔接。
 */
public final class Durations {
    /** 拆分网格：六十四分音符的 tick 数。 */
    public static final int GRID = 30;

    private static final NotatedValue WHOLE = new NotatedValue(NotatedValue.WHOLE, 0);
    private static final NotatedValue SIXTY_FOURTH = new NotatedValue(NotatedValue.SIXTY_FOURTH, 0);

    private Durations() {
    }

    /**
     * 拆分出的一个片段。
     *
     * @param tick         起始 tick（绝对）
     * @param duration     实际时长（tick）；通常等于 value 的名义时长，偏离网格时首/末片段除外
     * @param value        记谱时值
     * @param wholeBarRest 整小节休止（只会出现在 {@link #splitRest} 的结果里）
     */
    public record Piece(int tick, int duration, NotatedValue value, boolean wholeBarRest) {
        public Piece(int tick, int duration, NotatedValue value) {
            this(tick, duration, value, false);
        }

        public int endTick() {
            return tick + duration;
        }
    }

    /** 恰好为 ticks 的单个时值（全音符~六十四分，0 或 1 个附点）；没有则返回 null。 */
    public static NotatedValue valueOf(int ticks) {
        for (int type = NotatedValue.WHOLE; type <= NotatedValue.SIXTY_FOURTH; type++) {
            for (int dots = 0; dots <= 1; dots++) {
                NotatedValue v = new NotatedValue(type, dots);
                if (v.nominalTicks() == ticks) return v;
            }
        }
        return null;
    }

    /** 名义时长不超过 ticks 的最长时值（0 或 1 个附点）；ticks 小于六十四分时返回六十四分。 */
    public static NotatedValue valueAtMost(int ticks) {
        NotatedValue best = SIXTY_FOURTH;
        int bestTicks = 0;
        for (int type = NotatedValue.WHOLE; type <= NotatedValue.SIXTY_FOURTH; type++) {
            for (int dots = 0; dots <= 1; dots++) {
                NotatedValue v = new NotatedValue(type, dots);
                int n = v.nominalTicks();
                if (n > 0 && n <= ticks && n > bestTicks) {
                    best = v;
                    bestTicks = n;
                }
            }
        }
        return best;
    }

    /** 音符的拆分（见类说明）。start ≥ 0，end &gt; start。 */
    public static List<Piece> splitNote(int startTick, int endTick, TimeSigMap timeSigs) {
        return split(startTick, endTick, timeSigs, false);
    }

    /** 休止的拆分（见类说明）；整小节的空白为一个 wholeBarRest 片段。 */
    public static List<Piece> splitRest(int startTick, int endTick, TimeSigMap timeSigs) {
        return split(startTick, endTick, timeSigs, true);
    }

    private static List<Piece> split(int start, int end, TimeSigMap ts, boolean rest) {
        if (start < 0) throw new IllegalArgumentException("negative start " + start);
        if (end <= start) throw new IllegalArgumentException("empty range " + start + ".." + end);
        List<Piece> out = new ArrayList<>();
        int t = start;
        while (t < end) {
            int mi = ts.measureAt(t);
            // 弱起小节：实际范围 [起点, 起点 + 弱起长度)，但拍子强弱按"整小节里的相对位置"算（靠右对齐）
            int ms = ts.metricStartTick(mi);
            Meter m = Meter.atMeasure(ts, mi);
            int e = Math.min(end, ts.measureStartTick(mi) + ts.barTicks(mi));
            segment(t - ms, e - ms, m, rest, ms, out);
            t = e;
        }
        return out;
    }

    /** 小节内一段（相对 tick）。 */
    private static void segment(int s, int e, Meter m, boolean rest, int offset, List<Piece> out) {
        int bar = m.measureTicks();
        if (rest && s == 0 && e == bar) {
            out.add(new Piece(offset, bar, WHOLE, true));
            return;
        }
        int a = snap(s), b = snap(e);
        if (b <= a) {
            out.add(new Piece(offset + s, e - s, SIXTY_FOURTH));
            return;
        }
        List<int[]> iv = splitInMeasure(a, b, m, rest);
        for (int k = 0; k < iv.size(); k++) {
            int ps = k == 0 ? s : iv.get(k)[0];
            int pe = k == iv.size() - 1 ? e : iv.get(k)[1];
            NotatedValue v = valueOf(iv.get(k)[1] - iv.get(k)[0]);
            out.add(new Piece(offset + ps, pe - ps, v));
        }
    }

    private static int snap(int t) {
        return Math.floorDiv(t + GRID / 2, GRID) * GRID;
    }

    /**
     * 小节内 [a, b)（相对 tick，均在 {@link #GRID} 网格上）按规则拆分，返回 {起点, 终点} 列表。
     * 不处理整小节休止。
     */
    public static List<int[]> splitInMeasure(int a, int b, Meter m, boolean rest) {
        List<int[]> out = new ArrayList<>();
        splitInto(a, b, m, rest, out);
        return out;
    }

    private static void splitInto(int a, int b, Meter m, boolean rest, List<int[]> out) {
        if (b - a <= GRID || (rest ? restAllowed(a, b, m) : noteAllowed(a, b, m))) {
            out.add(new int[]{a, b});
            return;
        }
        boolean onBeat = m.isBeatStart(a);
        int best = -1, bestS = Integer.MIN_VALUE;
        for (int p = a + GRID; p < b; p += GRID) {
            int s = m.strength(p);
            if (s > bestS || (s == bestS && onBeat)) {
                best = p;
                bestS = s;
            }
        }
        splitInto(a, best, m, rest, out);
        splitInto(best, b, m, rest, out);
    }

    /** 小节内 [a, b) 能否写成单个音符。 */
    static boolean noteAllowed(int a, int b, Meter m) {
        if (valueOf(b - a) == null) return false;
        int bar = m.measureTicks();
        if (a == 0 && b == bar) return true;
        for (int p : m.majorDivisions()) {
            if (a < p && b > p) return a == 0 && m.isSimple() && 2 * p == bar;
        }
        Meter.Beat ba = m.beatAt(a);
        int inside = beatsInside(a, b, m);
        if (a == ba.start()) {
            if (inside == 0 || m.isSimple()) return true;
            return b == bar || m.isBeatStart(b);
        }
        if (inside == 0) {
            int g = m.alignment(a);
            if (g >= ba.subdivision()) return true;
            if (g == 0) return false;
            return multiplesInside(ba.start(), 2 * g, a, b) <= 1;
        }
        return inside == 1 && m.isSimple() && onSubdivision(a, m) && (b == bar || onSubdivision(b, m));
    }

    /** 小节内 [a, b) 能否写成单个休止符（不含整小节休止）。 */
    static boolean restAllowed(int a, int b, Meter m) {
        if (valueOf(b - a) == null) return false;
        int bar = m.measureTicks();
        if (beatsInside(a, b, m) > 0) {
            for (int p : m.majorDivisions()) {
                if (2 * p == bar && ((a == 0 && b == p) || (a == p && b == bar))) return true;
            }
            return false;
        }
        Meter.Beat ba = m.beatAt(a);
        if (a == ba.start()) return true;
        int g = m.alignment(a);
        if (g == 0) return false;
        int coarse = g >= ba.subdivision() ? ba.length() : 2 * g;
        int unit = Math.min(coarse, ba.subdivision());
        return multiplesInside(ba.start(), unit, a, b) == 0;
    }

    private static boolean onSubdivision(int t, Meter m) {
        Meter.Beat x = m.beatAt(t);
        return (t - x.start()) % x.subdivision() == 0;
    }

    /** 开区间 (a, b) 内的拍点数。 */
    private static int beatsInside(int a, int b, Meter m) {
        int c = 0;
        for (Meter.Beat x : m.beats()) if (x.start() > a && x.start() < b) c++;
        return c;
    }

    /** 开区间 (a, b) 内形如 origin + k·unit 的点数。 */
    private static int multiplesInside(int origin, int unit, int a, int b) {
        int c = 0;
        for (int p = a + 1; p < b; p++) if ((p - origin) % unit == 0) c++;
        return c;
    }
}
