package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 五线谱模型。
 * <ul>
 *   <li>谱号：音高（MIDI 编号，60 = 中央 C）中位数 ≥ 60 用高音谱号，否则低音谱号；若跨度 &gt; 2 个八度且
 *       最低音 &lt; 53（F3）、最高音 &gt; 67（G4），用大谱表：≥60 进高音谱表，&lt;60 进低音谱表
 *       （和弦可拆到两行）。大谱表两行各自独立排版节奏，小节数对齐。</li>
 *   <li>谱表位置：0 = 最下面一线，每上一格（线或间）+1，4 = 中间线，8 = 最上线。
 *       高音谱表最下线为 E4，低音谱表为 G2。</li>
 *   <li>符干：单音在中间线及以上朝下，以下朝上；和弦与连梁组看离中间线最远的音，
 *       上下等距时朝下（Gould）。全音符无符干。</li>
 *   <li>临时记号：与调号不同时显示，需要时用还原号；同一小节、同一谱表、同一位置（含八度）
 *       已显示过的不再重复，回到调号音时补还原号。被连音线连过来的音不标记号，
 *       也不改变本小节的记号状态（跨小节连音后，同小节后续同音仍需重新标出）。</li>
 * </ul>
 */
public final class StaffLayout {
    private StaffLayout() {
    }

    /** 谱号。 */
    public enum Clef {
        TREBLE(30), BASS(18);

        private final int bottomLineStep;

        Clef(int bottomLineStep) {
            this.bottomLineStep = bottomLineStep;
        }

        /** 最下线对应的自然音级序号（E4 = 30，G2 = 18）。 */
        public int bottomLineStep() {
            return bottomLineStep;
        }
    }

    /** 谱表形式。 */
    public enum StaffMode { TREBLE, BASS, GRAND }

    /** 符干方向。 */
    public enum Stem { UP, DOWN, NONE }

    /**
     * 谱表上的一个音。
     *
     * @param position    谱表位置（0 = 最下线，4 = 中间线）
     * @param ledgerLines 需要的加线数（上加或下加，由 position 正负判断方向）
     * @param accidental  需显示的临时记号（NONE 为不显示）
     */
    public record StaffNote(int pitch, SpelledPitch spelling, int position, int ledgerLines, Accidental accidental) {
    }

    /**
     * 谱表上的一个事件。休止符的 notes 为空、stem 为 NONE。
     *
     * @param wholeBarRest 整小节休止（画居中的全休止符）
     * @param beamGroup    连梁组号，-1 不连梁
     */
    public record StaffEvent(boolean rest, Duration duration, int start, int length, boolean wholeBarRest,
                             List<StaffNote> notes, Stem stem, int beamGroup,
                             boolean tieToNext, boolean tieFromPrevious, List<Integer> sourceIndices) {
        public StaffEvent {
            notes = List.copyOf(notes);
            sourceIndices = List.copyOf(sourceIndices);
        }
    }

    /** 一个小节。 */
    public record StaffMeasure(int index, List<StaffEvent> events, boolean isFinal) {
        public StaffMeasure {
            events = List.copyOf(events);
        }
    }

    /** 调号中的一个记号及其谱表位置。 */
    public record KeyGlyph(Accidental accidental, int position) {
    }

    /** 一行谱表。 */
    public record Staff(Clef clef, List<KeyGlyph> keySignature, List<StaffMeasure> measures) {
        public Staff {
            keySignature = List.copyOf(keySignature);
            measures = List.copyOf(measures);
        }
    }

    /**
     * 整首五线谱。大谱表时 staves 为 [高音, 低音]，否则只有一行。
     * 拍号数字取 timeSignature 的 numerator()/denominator()。
     */
    public record Score(StaffMode mode, KeySignature key, TimeSignature timeSignature, List<Staff> staves) {
        public Score {
            staves = List.copyOf(staves);
        }
    }

    /** 根据音域选择谱表形式。 */
    public static StaffMode chooseMode(List<SheetNote> notes) {
        if (notes.isEmpty()) return StaffMode.TREBLE;
        List<Integer> ps = new ArrayList<>();
        for (SheetNote n : notes) ps.add(n.pitch());
        Collections.sort(ps);
        int min = ps.get(0), max = ps.get(ps.size() - 1);
        if (max - min > 24 && min < 53 && max > 67) return StaffMode.GRAND;
        double median = ps.size() % 2 == 1 ? ps.get(ps.size() / 2)
                : (ps.get(ps.size() / 2 - 1) + ps.get(ps.size() / 2)) / 2.0;
        return median >= 60 ? StaffMode.TREBLE : StaffMode.BASS;
    }

    /** 自动选择谱表形式并排版。 */
    public static Score layout(SheetData sheet, RhythmGrid grid, int tonicPitchClass) {
        return layout(sheet, grid, tonicPitchClass, chooseMode(sheet.notes()));
    }

    /** 以指定谱表形式排版。 */
    public static Score layout(SheetData sheet, RhythmGrid grid, int tonicPitchClass, StaffMode mode) {
        KeySignature key = KeySignature.forMajorTonic(tonicPitchClass);
        List<Staff> staves = new ArrayList<>();
        if (mode == StaffMode.GRAND) {
            List<SheetNote> hi = new ArrayList<>(), lo = new ArrayList<>();
            List<Integer> hiIdx = new ArrayList<>(), loIdx = new ArrayList<>();
            for (int i = 0; i < sheet.notes().size(); i++) {
                SheetNote n = sheet.notes().get(i);
                if (n.pitch() >= 60) {
                    hi.add(n);
                    hiIdx.add(i);
                } else {
                    lo.add(n);
                    loIdx.add(i);
                }
            }
            int end = MeasureLayout.contentEnd(sheet.notes(), grid);
            staves.add(buildStaff(MeasureLayout.layout(hi, hiIdx, grid, end), Clef.TREBLE, key));
            staves.add(buildStaff(MeasureLayout.layout(lo, loIdx, grid, end), Clef.BASS, key));
        } else {
            Clef clef = mode == StaffMode.BASS ? Clef.BASS : Clef.TREBLE;
            staves.add(buildStaff(MeasureLayout.layout(sheet, grid), clef, key));
        }
        return new Score(mode, key, grid.timeSignature(), staves);
    }

    /** 由已排好的小节生成一行谱表（单谱表时也可直接使用）。 */
    public static Staff buildStaff(List<Measure> measures, Clef clef, KeySignature key) {
        List<KeyGlyph> glyphs = new ArrayList<>();
        for (int p : key.positions(clef)) glyphs.add(new KeyGlyph(key.type(), p));
        List<StaffMeasure> out = new ArrayList<>();
        for (Measure m : measures) out.add(buildMeasure(m, clef, key));
        return new Staff(clef, glyphs, out);
    }

    private static StaffMeasure buildMeasure(Measure m, Clef clef, KeySignature key) {
        Map<Integer, Integer> shown = new HashMap<>(); // 自然音级序号 → 本小节当前升降
        int n = m.events().size();
        List<List<StaffNote>> notesPer = new ArrayList<>();
        for (Event e : m.events()) {
            List<StaffNote> sn = new ArrayList<>();
            if (e instanceof NoteEvent ne) {
                for (int p : ne.pitches()) {
                    SpelledPitch sp = SpelledPitch.spell(p, key);
                    int step = sp.diatonicStep();
                    Accidental acc = Accidental.NONE;
                    if (!ne.tieFromPrevious()) {
                        int current = shown.getOrDefault(step, key.alterOf(sp.letter()));
                        if (current != sp.alter()) {
                            acc = Accidental.forAlter(sp.alter());
                            shown.put(step, sp.alter());
                        }
                    }
                    int pos = position(sp, clef);
                    sn.add(new StaffNote(p, sp, pos, ledgerLines(pos), acc));
                }
            }
            notesPer.add(sn);
        }
        // 符干：连梁组统一方向
        Map<Integer, int[]> groupRange = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int g = m.beamGroups().get(i);
            if (g < 0) continue;
            int[] r = groupRange.computeIfAbsent(g, k -> new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE});
            for (StaffNote s : notesPer.get(i)) {
                r[0] = Math.min(r[0], s.position());
                r[1] = Math.max(r[1], s.position());
            }
        }
        List<StaffEvent> events = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Event e = m.events().get(i);
            int g = m.beamGroups().get(i);
            List<StaffNote> sn = notesPer.get(i);
            if (e instanceof NoteEvent ne) {
                Stem stem;
                if (ne.duration().base() == NoteValue.WHOLE) {
                    stem = Stem.NONE;
                } else if (g >= 0) {
                    int[] r = groupRange.get(g);
                    stem = stemFor(r[0], r[1]);
                } else {
                    stem = stemFor(sn.get(0).position(), sn.get(sn.size() - 1).position());
                }
                events.add(new StaffEvent(false, ne.duration(), ne.start(), ne.length(), false, sn, stem, g,
                        ne.tieToNext(), ne.tieFromPrevious(), ne.sourceIndices()));
            } else {
                RestEvent r = (RestEvent) e;
                events.add(new StaffEvent(true, r.duration(), r.start(), r.length(), r.wholeBarRest(),
                        sn, Stem.NONE, -1, false, false, List.of()));
            }
        }
        return new StaffMeasure(m.index(), events, m.isFinal());
    }

    /** 音在谱表上的位置（0 = 最下线）。 */
    public static int position(SpelledPitch sp, Clef clef) {
        return sp.diatonicStep() - clef.bottomLineStep();
    }

    /** 某位置所需加线数。 */
    public static int ledgerLines(int position) {
        if (position <= -2) return -position / 2;
        if (position >= 10) return (position - 8) / 2;
        return 0;
    }

    /** 由最低、最高位置决定符干方向；与中间线等距时朝下。 */
    public static Stem stemFor(int minPos, int maxPos) {
        int up = maxPos - 4;
        int down = 4 - minPos;
        return up >= down ? Stem.DOWN : Stem.UP;
    }
}
