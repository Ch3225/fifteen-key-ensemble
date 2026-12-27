package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 简谱模型。
 * <ul>
 *   <li>音高：相对首调主音的级数 1..7；调外音一律写成下方级数的升号（#1 #2 #4 #5 #6）。
 *       八度点相对参考音 refPitch（不带点的“1”）：[ref, ref+11] 无点，往上每八度一个上加点，往下为负（下加点）。</li>
 *   <li>时值：八分 1 条减时线、十六分 2 条；二分 1 条增时线（“5 -”），附点二分 2 条，全音符 3 条；
 *       附点（四分/八分）用数字后的附点表示。</li>
 *   <li>休止符写 0，时值规则同音符；但长于四分的休止符改为每拍一个 0（6/8 为每个附点四分拍一个“0·”），
 *       不用增时线。</li>
 *   <li>减时线的连接分组沿用五线谱的连梁分组（{@link Beaming}）。</li>
 * </ul>
 */
public final class JianpuLayout {
    /** 常用简谱调名，下标为主音音级。 */
    public static final List<String> KEY_NAMES =
            List.of("C", "bD", "D", "bE", "E", "F", "#F", "G", "bA", "A", "bB", "B");
    private static final int[] DEGREE = {1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6, 7};
    private static final boolean[] SHARP = {false, true, false, true, false, false, true, false, true, false, true, false};

    private JianpuLayout() {
    }

    /**
     * 简谱中的一个音。
     *
     * @param degree     级数 1..7
     * @param accidental NONE 或 SHARP
     * @param octaveDots 八度点：正数为上加点个数，负数为下加点个数
     */
    public record Pitch(int degree, Accidental accidental, int octaveDots) {
    }

    /**
     * 一个简谱符号（音/和弦 或 休止 0）。
     *
     * @param rest           是否休止符 0
     * @param pitches        音（和弦从低到高）；休止符为空
     * @param underlines     减时线条数 0/1/2
     * @param dashes         增时线个数
     * @param dot            是否附点
     * @param tieToNext      是否连到下一个符号（连音线）
     * @param underlineGroup 减时线连接组号，-1 为不与其他符号相连
     * @param eventIndex     对应 {@link Measure#events()} 中的下标
     */
    public record Symbol(boolean rest, List<Pitch> pitches, int underlines, int dashes, boolean dot,
                         boolean tieToNext, int underlineGroup, int eventIndex) {
        public Symbol {
            pitches = List.copyOf(pitches);
        }
    }

    /** 一个小节的简谱符号。 */
    public record Bar(int index, List<Symbol> symbols, boolean isFinal) {
        public Bar {
            symbols = List.copyOf(symbols);
        }
    }

    /**
     * 整首简谱。
     *
     * @param keyLabel      如 "1=G"
     * @param timeSignature 如 "3/4"
     */
    public record Score(String keyLabel, String timeSignature, int tonicPitchClass, int refPitch, List<Bar> bars) {
        public Score {
            bars = List.copyOf(bars);
        }
    }

    /**
     * 生成简谱。
     *
     * @param tonicPitchClass 大调主音音级 0..11
     * @param refPitch        不带八度点的“1”的绝对音高，须满足 refPitch % 12 == tonicPitchClass
     */
    public static Score layout(List<Measure> measures, int tonicPitchClass, int refPitch) {
        if (Math.floorMod(refPitch, 12) != Math.floorMod(tonicPitchClass, 12)) {
            throw new IllegalArgumentException("refPitch does not match the tonic");
        }
        TimeSignature ts = measures.isEmpty() ? TimeSignature.FOUR_FOUR : measures.get(0).timeSignature();
        List<Bar> bars = new ArrayList<>();
        for (Measure m : measures) {
            List<Symbol> syms = new ArrayList<>();
            for (int i = 0; i < m.events().size(); i++) {
                Event e = m.events().get(i);
                int group = m.beamGroups().get(i);
                if (e instanceof NoteEvent n) {
                    List<Pitch> ps = new ArrayList<>();
                    for (int p : n.pitches()) ps.add(pitchOf(p, refPitch));
                    int[] mk = marks(n.duration());
                    syms.add(new Symbol(false, ps, mk[0], mk[1], mk[2] == 1, n.tieToNext(), group, i));
                } else {
                    addRest(syms, e, ts, group, i);
                }
            }
            bars.add(new Bar(m.index(), syms, m.isFinal()));
        }
        return new Score(keyLabel(tonicPitchClass), ts.label(), Math.floorMod(tonicPitchClass, 12), refPitch, bars);
    }

    private static void addRest(List<Symbol> syms, Event e, TimeSignature ts, int group, int index) {
        int unit = ts == TimeSignature.SIX_EIGHT ? 6 : 4;
        if (e.length() > unit) {
            Duration d = Duration.ofSixteenths(unit);
            int[] mk = marks(d);
            for (int k = 0; k < e.length() / unit; k++) {
                syms.add(new Symbol(true, Collections.emptyList(), mk[0], 0, mk[2] == 1, false, -1, index));
            }
        } else {
            int[] mk = marks(e.duration());
            syms.add(new Symbol(true, Collections.emptyList(), mk[0], mk[1], mk[2] == 1, false, group, index));
        }
    }

    /** 时值 → {减时线, 增时线, 附点(0/1)}。 */
    static int[] marks(Duration d) {
        return switch (d.base()) {
            case SIXTEENTH -> new int[]{2, 0, 0};
            case EIGHTH -> new int[]{1, 0, d.dotted() ? 1 : 0};
            case QUARTER -> new int[]{0, 0, d.dotted() ? 1 : 0};
            case HALF -> new int[]{0, d.dotted() ? 2 : 1, 0};
            case WHOLE -> new int[]{0, d.dotted() ? 5 : 3, 0};
        };
    }

    /** 单个音高的简谱表示。 */
    public static Pitch pitchOf(int pitch, int refPitch) {
        int rel = pitch - refPitch;
        int semi = Math.floorMod(rel, 12);
        return new Pitch(DEGREE[semi], SHARP[semi] ? Accidental.SHARP : Accidental.NONE, Math.floorDiv(rel, 12));
    }

    /** 调名标签，如 "1=bE"。 */
    public static String keyLabel(int tonicPitchClass) {
        return "1=" + KEY_NAMES.get(Math.floorMod(tonicPitchClass, 12));
    }

    /**
     * 自动选择参考音：取与主音同音级、使所有音高的中位数落在 [ref, ref+11] 的那个音，
     * 让多数音不带八度点。无音符时取中央 C 所在八度的主音。
     */
    public static int autoRefPitch(SheetData sheet, int tonicPitchClass) {
        int tonic = Math.floorMod(tonicPitchClass, 12);
        if (sheet.notes().isEmpty()) return 60 + tonic;
        List<Integer> ps = new ArrayList<>();
        for (SheetNote n : sheet.notes()) ps.add(n.pitch());
        Collections.sort(ps);
        int median = ps.get((ps.size() - 1) / 2);
        return tonic + 12 * Math.floorDiv(median - tonic, 12);
    }
}
