package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 量化与分小节：把网格音符变成按小节排好的音符/休止符事件。
 *
 * <h2>量化</h2>
 * 起点与终点分别量化到最近的十六分位置（{@link RhythmGrid#toSixteenths}），长度 = 终点 − 起点，
 * 为 0 时取一个十六分。量化后起点相同的音合成和弦，和弦长度取其中最长者；
 * 单声部排版：若持续到下一个起点之后，则在下一个起点处截断。空隙写成休止符。
 * 末小节用休止符补满并标记 isFinal。
 *
 * <h2>拆分（参照 Gould《Behind Bars》）</h2>
 * 跨小节线的音拆开并用连音线连接。小节内一段 [a,b) 若不能用单个（附点）音符表示，
 * 或违反下列规则，就在节拍层级最高的内部位置切开后递归处理
 * （层级：小节中部 &gt; 拍点 &gt; 八分位置 &gt; 十六分位置；同级时，若 a 在拍点上取最靠后的位置，
 * 否则取最靠前的位置，使切分尽快回到拍点）。
 * <ul>
 *   <li>音符：4/4 不跨小节中部，除非从第 1 拍开始（附点二分、全音符）；6/8 不跨中部，
 *       除非是占满整小节的附点二分。从拍点开始的音可延续任意可表示长度（如 3/4 第 2 拍的二分音符）。
 *       不在拍点开始的音最多跨过一个拍点，且起止都须在八分位置上（如“八分-四分-八分”切分可写成一个四分）；
 *       6/8 拍内，从十六分位置开始的音最多跨过一个八分脉冲。</li>
 *   <li>休止符：整小节休止写为全休止符（wholeBarRest）。其余休止符不得跨拍，
 *       唯一例外是 4/4 第 1–2 拍或第 3–4 拍的二分休止符（3/4 中按拍写两个四分休止符）；
 *       拍内不从拍点开始的休止符不得跨八分位置（例如 6/8 中第 2–3 个八分写成两个八分休止符）。
 *       因而附点休止符只会出现在拍内且从拍点开始。</li>
 * </ul>
 */
public final class MeasureLayout {
    private MeasureLayout() {
    }

    /** 用给定网格排版整张乐谱。 */
    public static List<Measure> layout(SheetData sheet, RhythmGrid grid) {
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < sheet.notes().size(); i++) idx.add(i);
        return layout(sheet.notes(), idx, grid, 0);
    }

    /** 量化后的内容终点（十六分）。 */
    static int contentEnd(List<SheetNote> notes, RhythmGrid grid) {
        int end = 0;
        for (SheetNote n : notes) {
            int s = grid.toSixteenths(n.time());
            int e = Math.max(s + 1, grid.toSixteenths(n.time() + n.length()));
            end = Math.max(end, e);
        }
        return end;
    }

    /**
     * 排版一组音符。
     *
     * @param notes         音符
     * @param sourceIndices 每个音符在原谱中的下标
     * @param minSixteenths 总长至少为此值（用于大谱表两行对齐）
     */
    static List<Measure> layout(List<SheetNote> notes, List<Integer> sourceIndices, RhythmGrid grid,
                                int minSixteenths) {
        TimeSignature ts = grid.timeSignature();
        int bar = ts.barSixteenths();

        // 1. 量化并按起点组成和弦
        TreeMap<Integer, List<Integer>> byOnset = new TreeMap<>();
        Map<Integer, Integer> chordEnd = new TreeMap<>();
        for (int i = 0; i < notes.size(); i++) {
            SheetNote n = notes.get(i);
            int s = grid.toSixteenths(n.time());
            int e = Math.max(s + 1, grid.toSixteenths(n.time() + n.length()));
            byOnset.computeIfAbsent(s, k -> new ArrayList<>()).add(i);
            chordEnd.merge(s, e, Math::max);
        }

        // 2. 生成时间线片段：音符段 + 休止段
        List<Segment> segments = new ArrayList<>();
        int cursor = 0;
        for (var entry : byOnset.entrySet()) {
            int s = entry.getKey();
            Integer next = byOnset.higherKey(s);
            int e = chordEnd.get(s);
            if (next != null) e = Math.min(e, next);
            if (s > cursor) segments.add(new Segment(cursor, s, null, null));
            TreeSet<Integer> pitches = new TreeSet<>();
            List<Integer> src = new ArrayList<>();
            for (int i : entry.getValue()) {
                pitches.add(notes.get(i).pitch());
                src.add(sourceIndices.get(i));
            }
            segments.add(new Segment(s, e, new ArrayList<>(pitches), src));
            cursor = e;
        }
        int total = Math.max(cursor, minSixteenths);
        int bars = Math.max(1, (total + bar - 1) / bar);
        int totalLen = bars * bar;
        if (cursor < totalLen) segments.add(new Segment(cursor, totalLen, null, null));

        // 3. 按小节拆分
        List<List<Event>> perBar = new ArrayList<>();
        for (int i = 0; i < bars; i++) perBar.add(new ArrayList<>());
        for (Segment seg : segments) {
            List<int[]> pieces = new ArrayList<>();
            for (int p = seg.start; p < seg.end; ) {
                int m = p / bar;
                int q = Math.min(seg.end, (m + 1) * bar);
                int off = m * bar;
                for (int[] iv : split(p - off, q - off, ts, seg.isRest())) {
                    pieces.add(new int[]{m, iv[0], iv[1]});
                }
                p = q;
            }
            for (int k = 0; k < pieces.size(); k++) {
                int[] pc = pieces.get(k);
                int a = pc[1], b = pc[2];
                List<Event> target = perBar.get(pc[0]);
                if (seg.isRest()) {
                    if (a == 0 && b == bar) {
                        target.add(new RestEvent(Duration.WHOLE, 0, bar, true));
                    } else {
                        target.add(new RestEvent(Duration.ofSixteenths(b - a), a, b - a, false));
                    }
                } else {
                    target.add(new NoteEvent(seg.pitches, Duration.ofSixteenths(b - a), a,
                            k < pieces.size() - 1, k > 0, seg.sources));
                }
            }
        }

        // 4. 组装小节 + 连梁
        List<Measure> out = new ArrayList<>();
        for (int i = 0; i < bars; i++) {
            List<Event> ev = perBar.get(i);
            out.add(new Measure(i, ts, ev, Beaming.beamGroups(ev, ts), i == bars - 1));
        }
        return out;
    }

    /** 把小节内 [a,b) 拆成合乎记谱规则的若干段（每段 = 一个音符/休止符）。 */
    static List<int[]> split(int a, int b, TimeSignature ts, boolean rest) {
        List<int[]> out = new ArrayList<>();
        splitInto(a, b, ts, rest, out);
        return out;
    }

    private static void splitInto(int a, int b, TimeSignature ts, boolean rest, List<int[]> out) {
        if (rest ? restAllowed(a, b, ts) : noteAllowed(a, b, ts)) {
            out.add(new int[]{a, b});
            return;
        }
        boolean onBeat = a % ts.beatSixteenths() == 0;
        int best = -1, bestRank = -1;
        for (int p = a + 1; p < b; p++) {
            int r = ts.rank(p);
            if (r > bestRank || (r == bestRank && onBeat)) {
                best = p;
                bestRank = r;
            }
        }
        splitInto(a, best, ts, rest, out);
        splitInto(best, b, ts, rest, out);
    }

    /** 小节内 [a,b) 能否写成单个音符。 */
    static boolean noteAllowed(int a, int b, TimeSignature ts) {
        int len = b - a;
        if (len > ts.barSixteenths() || Duration.ofSixteenths(len) == null) return false;
        int major = ts.majorDivision();
        if (major > 0 && a < major && b > major) {
            // 跨小节中部：4/4 只允许从第 1 拍开始（附点二分/全音符），6/8 只允许占满整小节
            return a == 0 && (ts == TimeSignature.FOUR_FOUR || b == ts.barSixteenths());
        }
        int beat = ts.beatSixteenths();
        if (a % beat == 0) return true;
        int beatsInside = countMultiples(beat, a, b);
        if (beatsInside == 0) {
            if (ts != TimeSignature.SIX_EIGHT || a % 2 == 0) return true;
            return countMultiples(2, a, b) <= 1;
        }
        return beatsInside == 1 && a % 2 == 0 && b % 2 == 0;
    }

    /** 小节内 [a,b) 能否写成单个休止符。 */
    static boolean restAllowed(int a, int b, TimeSignature ts) {
        int len = b - a;
        if (a == 0 && len == ts.barSixteenths()) return true;
        if (Duration.ofSixteenths(len) == null) return false;
        int beat = ts.beatSixteenths();
        if (countMultiples(beat, a, b) > 0) {
            return ts == TimeSignature.FOUR_FOUR && len == 8 && (a == 0 || a == 8);
        }
        if (a % beat == 0) return true;
        return countMultiples(2, a, b) == 0;
    }

    /** 开区间 (a,b) 内 unit 的倍数个数。 */
    private static int countMultiples(int unit, int a, int b) {
        int c = 0;
        for (int p = a + 1; p < b; p++) if (p % unit == 0) c++;
        return c;
    }

    private record Segment(int start, int end, List<Integer> pitches, List<Integer> sources) {
        boolean isRest() {
            return pitches == null;
        }
    }
}
