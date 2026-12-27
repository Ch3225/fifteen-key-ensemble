package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.RhythmGrid;
import io.github.ch3225.fifteenkey.core.sheet.RhythmInference;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 原版（Music Maker）乐谱 ↔ 新乐谱。
 *
 * <h2>原版 → 新（{@link #convert}）</h2>
 * <ul>
 *   <li>每张原版乐谱成为一个 {@link Part}：默认乐器取 prevInstrument（负数按 0 并提示），
 *       名称取乐谱标题（空则 "Part n"）；乐谱标题取第一张的标题。</li>
 *   <li>音高：MIDI = MM 音高 + {@link #MM_TO_MIDI_OFFSET}（见该常量的说明）。音量字节 0..127 直接作 velocity。</li>
 *   <li>时间以第一张乐谱为基准。每四分音符格数 spb 由 {@link RhythmInference} 推断（可覆盖）：
 *       所有乐谱 bps 相同（{@link #canMerge}）时把全部音符合在一起推断，使各声部共用同一网格；
 *       否则只用第一张。bpm = 60 × bps / spb（bpm×100 不是整数时四舍五入并提示漂移）；
 *       1 格 = PPQ / spb tick（不能整除时四舍五入到最近 tick 并提示）。</li>
 *   <li>bps 与基准相同的乐谱同样无损换算。bps 不同的乐谱按实际秒数换算到基准时间轴：
 *       若全部位置都恰好落在整数 tick 上则直接使用，否则整张量化到十六分音符（120 tick），
 *       并列出位置移动超过 10 ms 的音（每张最多 {@value #MAX_DETAIL_WARNINGS} 条明细 + 汇总）。</li>
 *   <li>拍号取推断出的 {@link RhythmGrid}（按第一张的 hl）；调号取覆盖音符最多的大调
 *       （并列时取变音记号少的，再并列取升号调）。</li>
 *   <li>休止不存储（隐式）。同一起点的音合成一个和弦：时长取最长者、力度取最大者、重复音高去重。
 *       每行谱表只用一条旋律线：和弦持续到下一起点之后时在下一起点截断，并提示被截短的音数。</li>
 *   <li>谱表：不按音高逐个音分（决策 #52）。{@link StaffSplitter} 分得出“主旋律一层 + 低音区的和声一层”时用大谱表，
 *       两层各写一行；只有一层时用一行：音高中位数 ≥ MIDI 60 → 高音谱表，否则低音谱表。</li>
 * </ul>
 *
 * <h2>新 → 原版（{@link #toLegacy}）</h2>
 * 一个声部 → 一张原版乐谱：所有旋律线、谱表摊平成音符，延音线合并成一个长音，和弦拆成同一格的多个音。
 * 速度取 tick 0 处的速度并视为恒速。tick → 格：
 * <ul>
 *   <li>bps 给定：1 格 = 1/bps 秒，按 tick 0 速度换算后四舍五入到整格（速度不变，位置可能取整）。</li>
 *   <li>bps = 0（自动）：取全曲所有声部音符起止 tick 与全音符的最大公约数 g 作网格
 *       （同一乐谱导出的各声部因此 bps 相同，可再合并），1 格 = g/k tick，
 *       在 bps = bpm × PPQ × k /(60 g) 不超过 50 的 k 中选 bps 取整误差最小的（并列取最小 k）；
 *       位置无损，速度可能因 bps 取整略变（提示）。网格细到 bps &gt; 50 时退回 bps = 50 并取整位置。</li>
 *   <li>hl 取首个拍号一小节的格数（须为 1..127 的整数，否则用默认 12）。</li>
 * </ul>
 * 无法表示的信息给出提示：速度/拍号变化、滑音、不在格上的连音、超出音域的音（丢弃）、
 * 超过 {@value #MM_MAX_LENGTH} 格的音（截到 127）、超出 {@value #MM_MAX_TIME} 格的音（丢弃）、
 * 同格同音高的重复音（合并取长者）、力度记号与渐强渐弱（只导出每个音自己的力度，velocity 原样作音量）。
 * 输出音符按 (格, 音高) 排序。原版 → 新 → 原版在单一 bps、网格可表示、同起点的音等长等音量、
 * 无重叠、hl 等于小节格数时完全一致。
 */
public final class LegacyConverter {
    /**
     * Music Maker 音高编号 → MIDI 的偏移（MIDI = MM + 偏移）。取 0：NoteEvent.note 本身就是 MIDI 编号。
     * <p>依据（Music Maker 源码与已安装的 1.20.1-1.2.0 jar）：IItemInstrument.MIN_NOTE = 21，
     * 乐器按键编号 id = note - 21；乐谱编辑器把 note 60 标为 C4；MIDI 键盘输入直接对应 note。
     * XercaSheets 把 note 原样放进 SheetNote.pitch，core.sheet 也按 MIDI（60 = 中央 C）处理。</p>
     */
    public static final int MM_TO_MIDI_OFFSET = 0;
    /** Music Maker 能发声的最低音高编号（IItemInstrument.MIN_NOTE）。 */
    public static final int MM_MIN_NOTE = 21;
    /** Music Maker 能发声的最高音高编号（MIN_NOTE + TOTAL_NOTES − 1）。 */
    public static final int MM_MAX_NOTE = 116;
    /** 原版音符最长格数（NoteEvent.length 是有符号 byte）。 */
    public static final int MM_MAX_LENGTH = 127;
    /** 原版音符最大起始格（NoteEvent.time 是 short）。 */
    public static final int MM_MAX_TIME = 32767;
    /** 原版 bps 下限。 */
    public static final int MIN_BPS = 1;
    /** 原版 bps 上限。 */
    public static final int MAX_BPS = 50;
    /** 不同 bps 乐谱量化用的网格：十六分音符。 */
    public static final int QUANT_TICKS = Score.PPQ / 4;
    /** 位置移动超过此值（秒）的音写入提示。 */
    public static final double SHIFT_WARN_SECONDS = 0.010;
    /** 中央 C 的 MIDI 编号。 */
    public static final int MIDDLE_C = 60;
    /** 每张乐谱最多列出的移动明细条数。 */
    static final int MAX_DETAIL_WARNINGS = 20;

    /**
     * 一张原版乐谱及其物品上的附加信息。
     *
     * @param data           音符与 bps、hl
     * @param prevInstrument 乐谱记录的乐器编号
     * @param title          标题（null 按空串）
     */
    public record LegacySheet(SheetData data, int prevInstrument, String title) {
        public LegacySheet {
            Objects.requireNonNull(data, "data");
            title = title == null ? "" : title;
        }
    }

    private record RawNote(int tick, int end, int midi, int velocity) {
    }

    private LegacyConverter() {
    }

    // ======================= 原版 → 新 =======================

    /** 合成层的检查：至少一张且所有乐谱 bps 相同时才允许合并。 */
    public static boolean canMerge(List<SheetData> sheets) {
        if (sheets.isEmpty()) return false;
        int bps = sheets.get(0).bps();
        for (SheetData s : sheets) {
            if (s.bps() != bps) return false;
        }
        return true;
    }

    /** 转换时会用到的自动推断网格（供转换界面显示和修改）。 */
    public static RhythmGrid inferGrid(List<SheetData> sheets) {
        if (sheets.isEmpty()) throw new IllegalArgumentException("need at least one sheet");
        return RhythmInference.infer(inferenceSheet(sheets));
    }

    /** bps 全相同时把所有音符合成一张用于推断（hl 取第一张），否则只用第一张。 */
    private static SheetData inferenceSheet(List<SheetData> sheets) {
        SheetData first = sheets.get(0);
        if (sheets.size() == 1 || !canMerge(sheets)) return first;
        List<SheetNote> all = new ArrayList<>();
        for (SheetData s : sheets) all.addAll(s.notes());
        return new SheetData(all, first.bps(), first.highlightInterval());
    }

    private static List<SheetData> datas(List<LegacySheet> sheets) {
        List<SheetData> out = new ArrayList<>(sheets.size());
        for (LegacySheet s : sheets) out.add(s.data());
        return out;
    }

    /** 自动推断网格后转换。 */
    public static ConversionResult convert(List<LegacySheet> sheets) {
        return convert(sheets, null);
    }

    /** 指定每四分音符格数（拍号仍按第一张的 hl 推断）。 */
    public static ConversionResult convert(List<LegacySheet> sheets, int slotsPerBeat) {
        if (sheets.isEmpty()) throw new IllegalArgumentException("need at least one sheet");
        SheetData inf = inferenceSheet(datas(sheets));
        return convert(sheets, new RhythmGrid(slotsPerBeat, RhythmInference.inferTimeSignature(inf, slotsPerBeat)));
    }

    /**
     * 转换。
     *
     * @param sheets 原版乐谱（1 张起，顺序即声部顺序）
     * @param grid   节奏网格；null 表示自动推断
     */
    public static ConversionResult convert(List<LegacySheet> sheets, RhythmGrid grid) {
        if (sheets.isEmpty()) throw new IllegalArgumentException("need at least one sheet");
        for (LegacySheet s : sheets) {
            if (s.data().bps() < 1) throw new IllegalArgumentException("bps < 1: " + s.data().bps());
        }
        List<String> warnings = new ArrayList<>();
        LegacySheet ref = sheets.get(0);
        RhythmGrid g = grid != null ? grid : inferGrid(datas(sheets));
        int spb = g.slotsPerBeat();
        int refBps = ref.data().bps();

        long bpmNum = 6000L * refBps; // bpm×100 = bpmNum / spb
        int bpm100 = (int) Math.round((double) bpmNum / spb);
        if (bpmNum % spb != 0) {
            double exact = (double) bpmNum / spb;
            warnings.add(String.format(Locale.ROOT,
                    "tempo %.4f bpm rounded to %.2f bpm (timing drifts %.1f ms per minute)",
                    exact / 100, bpm100 / 100.0, Math.abs(bpm100 - exact) / exact * 60000));
        }
        if (Score.PPQ % spb != 0) {
            warnings.add("slotsPerBeat " + spb + " does not divide PPQ " + Score.PPQ
                    + "; positions rounded to the nearest tick");
        }

        List<Part> parts = new ArrayList<>();
        List<Integer> allMidi = new ArrayList<>();
        for (int i = 0; i < sheets.size(); i++) {
            LegacySheet s = sheets.get(i);
            List<RawNote> raw = mapNotes(i, s.data(), refBps, spb, warnings);
            for (RawNote r : raw) allMidi.add(r.midi());
            parts.add(buildPart(i, s, raw, warnings));
        }
        ScoreMeta meta = new ScoreMeta(ref.title(), "", 1);
        KeySigMap keys = new KeySigMap(List.of(new KeySigMap.Change(0, inferFifths(allMidi))));
        Score score = new Score(meta, TempoMap.constant(bpm100), TimeSigMap.of(g.timeSignature()), keys, parts);
        return new ConversionResult(score, warnings);
    }

    /** 格 → tick（tick = slot × refBps × PPQ / (bps × spb)），并换算音高、力度。 */
    private static List<RawNote> mapNotes(int index, SheetData data, int refBps, int spb, List<String> warnings) {
        List<SheetNote> notes = data.notes();
        List<RawNote> out = new ArrayList<>(notes.size());
        long num = (long) refBps * Score.PPQ;
        long den = (long) data.bps() * spb;
        boolean quantize = false;
        if (data.bps() != refBps) {
            for (SheetNote n : notes) {
                if ((n.time() * num) % den != 0 || ((long) (n.time() + n.length()) * num) % den != 0) {
                    quantize = true;
                    break;
                }
            }
        }
        String label = "sheet " + (index + 1);
        int moved = 0;
        int clamped = 0;
        double maxShift = 0;
        List<String> details = new ArrayList<>();
        for (int k = 0; k < notes.size(); k++) {
            SheetNote n = notes.get(k);
            long startNum = n.time() * num;
            long endNum = (long) (n.time() + n.length()) * num;
            int tick;
            int end;
            if (quantize) {
                tick = (int) roundToGrid(startNum, den, QUANT_TICKS);
                end = (int) Math.max(roundToGrid(endNum, den, QUANT_TICKS), tick + QUANT_TICKS);
                // 1 tick 在基准时间轴上 = spb / (PPQ × refBps) 秒
                double shift = Math.abs(tick - (double) startNum / den) * spb / ((double) Score.PPQ * refBps);
                if (shift > SHIFT_WARN_SECONDS) {
                    moved++;
                    maxShift = Math.max(maxShift, shift);
                    if (details.size() < MAX_DETAIL_WARNINGS) {
                        details.add(String.format(Locale.ROOT, "%s note %d (pitch %d, slot %d): moved %.1f ms",
                                label, k, n.pitch(), n.time(), shift * 1000));
                    }
                }
            } else {
                tick = (int) roundDiv(startNum, den);
                end = (int) Math.max(roundDiv(endNum, den), tick + 1);
            }
            int midi = n.pitch() + MM_TO_MIDI_OFFSET;
            if (midi < 0 || midi > 127) {
                clamped++;
                midi = Math.max(0, Math.min(127, midi));
            }
            int vel = Math.max(0, Math.min(127, n.volume()));
            out.add(new RawNote(tick, end, midi, vel));
        }
        if (quantize) {
            String msg = label + " (bps " + data.bps() + " vs reference " + refBps
                    + "): positions quantized to 1/16 notes";
            if (moved > 0) {
                msg += String.format(Locale.ROOT, "; %d notes moved more than 10 ms (max %.1f ms)", moved, maxShift * 1000);
            }
            warnings.add(msg);
            warnings.addAll(details);
            if (moved > details.size()) {
                warnings.add(label + ": " + (moved - details.size()) + " more moved notes not listed");
            }
        }
        if (clamped > 0) warnings.add(label + ": " + clamped + " notes outside MIDI 0..127 clamped");
        return out;
    }

    private static Part buildPart(int index, LegacySheet s, List<RawNote> raw, List<String> warnings) {
        String label = "sheet " + (index + 1);
        String name = s.title().isBlank() ? "" : s.title(); // 不替作者起名字：没名字的声部由界面按观看者的语言显示
        int ins = s.prevInstrument();
        if (ins < 0) {
            warnings.add(label + ": invalid instrument " + ins + ", using 0");
            ins = 0;
        }
        List<Integer> midis = new ArrayList<>(raw.size());
        for (RawNote r : raw) midis.add(r.midi());
        List<StaffSplitter.Note> sounding = new ArrayList<>(raw.size());
        for (RawNote r : raw) sounding.add(new StaffSplitter.Note(r.tick(), r.end(), r.midi()));
        boolean[] lowerLayer = StaffSplitter.lowerLayer(sounding); // null = 只有一层
        StaffType type = lowerLayer != null ? StaffType.GRAND : chooseStaffType(midis);
        int[] truncated = {0};
        List<Voice> voices = new ArrayList<>();
        if (type == StaffType.GRAND) {
            List<RawNote> upper = new ArrayList<>();
            List<RawNote> lower = new ArrayList<>();
            for (int i = 0; i < raw.size(); i++) (lowerLayer[i] ? lower : upper).add(raw.get(i));
            voices.add(new Voice(0, toChords(upper, truncated)));
            voices.add(new Voice(1, toChords(lower, truncated)));
        } else {
            voices.add(new Voice(0, toChords(raw, truncated)));
        }
        if (truncated[0] > 0) {
            warnings.add(label + ": " + truncated[0] + " notes shortened at the next onset to keep a single voice line");
        }
        return new Part(name, ins, type, voices);
    }

    /** 同起点合成和弦（时长取最长、力度取最大、音高去重），并在下一起点截断。 */
    private static List<Event> toChords(List<RawNote> notes, int[] truncated) {
        TreeMap<Integer, List<RawNote>> byTick = new TreeMap<>();
        for (RawNote r : notes) byTick.computeIfAbsent(r.tick(), t -> new ArrayList<>()).add(r);
        List<Event> out = new ArrayList<>(byTick.size());
        for (Map.Entry<Integer, List<RawNote>> e : byTick.entrySet()) {
            int tick = e.getKey();
            Integer next = byTick.higherKey(tick);
            int end = 0;
            int vel = 0;
            TreeSet<Integer> midis = new TreeSet<>();
            for (RawNote r : e.getValue()) {
                end = Math.max(end, r.end());
                vel = Math.max(vel, r.velocity());
                midis.add(r.midi());
            }
            if (next != null && end > next) {
                for (RawNote r : e.getValue()) {
                    if (r.end() > next) truncated[0]++;
                }
                end = next;
            }
            List<NotePitch> ps = new ArrayList<>(midis.size());
            for (int m : midis) ps.add(NotePitch.of(m));
            out.add(new ChordEvent(tick, end - tick, ps, vel, null, null));
        }
        return out;
    }

    /** 只有一层的声部用哪种谱表：音高中位数在中央 C 及以上用高音谱表，否则低音谱表。两层的由 {@link StaffSplitter} 定，不在这里。 */
    static StaffType chooseStaffType(List<Integer> midis) {
        if (midis.isEmpty()) return StaffType.SINGLE_TREBLE;
        List<Integer> sorted = new ArrayList<>(midis);
        Collections.sort(sorted);
        int n = sorted.size();
        int twiceMedian = sorted.get((n - 1) / 2) + sorted.get(n / 2);
        return twiceMedian >= 2 * MIDDLE_C ? StaffType.SINGLE_TREBLE : StaffType.SINGLE_BASS;
    }

    /** 覆盖音符最多的大调（候选为常规 12 调 −5..6），并列取变音记号少者、再取升号调。 */
    static int inferFifths(List<Integer> midis) {
        if (midis.isEmpty()) return 0;
        int[] count = new int[12];
        for (int m : midis) count[Math.floorMod(m, 12)]++;
        int[] order = {0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 6};
        int[] scale = {0, 2, 4, 5, 7, 9, 11};
        int best = 0;
        int bestCover = -1;
        for (int f : order) {
            int tonic = Math.floorMod(7 * f, 12);
            int cover = 0;
            for (int d : scale) cover += count[(tonic + d) % 12];
            if (cover > bestCover) {
                bestCover = cover;
                best = f;
            }
        }
        return best;
    }

    // ======================= 新 → 原版 =======================

    /**
     * 把一个声部导出成一张原版乐谱。
     *
     * @param score     乐谱
     * @param partIndex 声部下标
     * @param bps       目标 bps（1..50）；0 = 自动选择
     */
    public static LegacyExport toLegacy(Score score, int partIndex, int bps) {
        if (partIndex < 0 || partIndex >= score.parts().size()) {
            throw new IllegalArgumentException("no part " + partIndex);
        }
        if (bps != 0 && (bps < MIN_BPS || bps > MAX_BPS)) {
            throw new IllegalArgumentException("bps must be 0 (auto) or " + MIN_BPS + ".." + MAX_BPS + ": " + bps);
        }
        Part part = score.parts().get(partIndex);
        TempoMap tempo = score.tempo();
        List<String> warnings = new ArrayList<>();
        int bpm100 = tempo.initialBpm100();
        if (!tempo.isConstant()) {
            warnings.add(String.format(Locale.ROOT,
                    "tempo changes cannot be stored in old sheets; using %.2f bpm throughout", bpm100 / 100.0));
        }
        if (score.timeSigs().changes().size() > 1) {
            warnings.add("time signature changes cannot be stored in old sheets; highlight uses the first one");
        }
        List<ScoreTimeline.SoundingNote> notes = ScoreTimeline.soundingNotes(part, tempo);

        // tick → 格：slot = tick × num / den
        long num;
        long den;
        int outBps;
        if (bps != 0) {
            outBps = bps;
            num = 6000L * bps;
            den = (long) Score.PPQ * bpm100;
        } else {
            // 网格取全曲所有声部的公约数：同一乐谱导出的各声部 bps 相同，之后还能再合并
            long g = 4L * Score.PPQ;
            boolean any = false;
            for (Part other : score.parts()) {
                List<ScoreTimeline.SoundingNote> ns = other == part ? notes : ScoreTimeline.soundingNotes(other, tempo);
                for (ScoreTimeline.SoundingNote n : ns) {
                    any = true;
                    g = gcd(g, n.startTick());
                    g = gcd(g, n.endTick());
                }
            }
            if (!any) g = QUANT_TICKS;
            long scale = (long) bpm100 * Score.PPQ; // bps(k) = scale × k / (6000 g)
            long d = 6000L * g;
            int bestK = -1;
            int bestBps = 0;
            double bestErr = Double.MAX_VALUE;
            for (int k = 1; k <= 1_000_000; k++) {
                long x = scale * k;
                long r = roundDiv(x, d);
                if (r > MAX_BPS) break;
                if (r < MIN_BPS) continue;
                double err = Math.abs((double) (r * d - x)) / x;
                if (err < bestErr - 1e-12) {
                    bestErr = err;
                    bestK = k;
                    bestBps = (int) r;
                    if (r * d == x) break;
                }
            }
            if (bestK > 0) {
                outBps = bestBps;
                num = bestK;
                den = g;
                if (bestErr > 0) {
                    double bpm = bpm100 / 100.0;
                    double exactBps = (double) scale * bestK / d;
                    double played = bpm * bestBps / exactBps;
                    warnings.add(String.format(Locale.ROOT,
                            "%.2f bpm needs %.4f slots per second; old sheet uses bps %d and plays at %.2f bpm (%+.2f%%)",
                            bpm, exactBps, bestBps, played, (played / bpm - 1) * 100));
                }
            } else {
                outBps = MAX_BPS;
                num = 6000L * MAX_BPS;
                den = (long) Score.PPQ * bpm100;
                warnings.add("rhythm grid is finer than " + MAX_BPS + " slots per second; positions rounded");
            }
        }

        int moved = 0;
        double maxShift = 0;
        int glissandi = 0;
        int outOfRange = 0;
        int tooLate = 0;
        int tooLong = 0;
        int merged = 0;
        TreeMap<Long, int[]> byKey = new TreeMap<>(); // (格, MM 音高) → {time, pitch, length, volume}
        for (ScoreTimeline.SoundingNote n : notes) {
            if (n.gliss() != null) glissandi++;
            long sNum = (long) n.startTick() * num;
            long eNum = (long) n.endTick() * num;
            long s = roundDiv(sNum, den);
            long e = roundDiv(eNum, den);
            if (sNum % den != 0 || eNum % den != 0) {
                moved++;
                double shift = Math.max(Math.abs(s * den - sNum), Math.abs(e * den - eNum)) / (double) den / outBps;
                maxShift = Math.max(maxShift, shift);
            }
            int mm = n.midi() - MM_TO_MIDI_OFFSET;
            if (mm < MM_MIN_NOTE || mm > MM_MAX_NOTE) {
                outOfRange++;
                continue;
            }
            if (s < 0 || s > MM_MAX_TIME) {
                tooLate++;
                continue;
            }
            long len = Math.max(1, e - s);
            if (len > MM_MAX_LENGTH) {
                tooLong++;
                len = MM_MAX_LENGTH;
            }
            int vol = Math.max(0, Math.min(127, n.velocity()));
            long key = s * 256 + mm;
            int[] prev = byKey.get(key);
            if (prev != null) {
                merged++;
                prev[2] = Math.max(prev[2], (int) len);
                prev[3] = Math.max(prev[3], vol);
            } else {
                byKey.put(key, new int[]{(int) s, mm, (int) len, vol});
            }
        }
        int offGridTuplets = 0;
        for (Voice v : part.voices()) {
            for (Event ev : v.events()) {
                if (ev instanceof ChordEvent && ev.tuplet() != null
                        && (((long) ev.tick() * num) % den != 0 || ((long) ev.endTick() * num) % den != 0)) {
                    offGridTuplets++;
                }
            }
        }
        if (moved > 0) {
            warnings.add(String.format(Locale.ROOT,
                    "%d notes are not on the slot grid; positions rounded (max shift %.1f ms)", moved, maxShift * 1000));
        }
        if (offGridTuplets > 0) warnings.add(offGridTuplets + " tuplet notes are not on the slot grid and were rounded");
        if (glissandi > 0) warnings.add(glissandi + " glissandi dropped (old sheets cannot store them)");
        if (outOfRange > 0) {
            warnings.add(outOfRange + " notes outside the Music Maker range (MIDI "
                    + (MM_MIN_NOTE + MM_TO_MIDI_OFFSET) + ".." + (MM_MAX_NOTE + MM_TO_MIDI_OFFSET) + ") dropped");
        }
        if (tooLate > 0) warnings.add(tooLate + " notes starting after slot " + MM_MAX_TIME + " dropped");
        if (tooLong > 0) warnings.add(tooLong + " notes longer than " + MM_MAX_LENGTH + " slots shortened to " + MM_MAX_LENGTH);
        if (merged > 0) warnings.add(merged + " notes with the same slot and pitch merged (longest kept)");
        if (!part.dynamics().isEmpty() || !part.hairpins().isEmpty()) {
            warnings.add("dynamic marks and hairpins are not exported; each note keeps its own velocity as volume");
        }

        List<SheetNote> out = new ArrayList<>(byKey.size());
        for (int[] a : byKey.values()) out.add(new SheetNote(a[1], a[0], a[2], a[3]));
        out.sort(Comparator.comparingInt(SheetNote::time).thenComparingInt(SheetNote::pitch));
        int hl = SheetData.DEFAULT_HIGHLIGHT;
        long barNum = (long) score.timeSigs().changes().get(0).measureTicks() * num;
        if (barNum % den == 0 && barNum / den >= 1 && barNum / den <= 127) hl = (int) (barNum / den);
        String title = part.name().isBlank() ? score.meta().title() : part.name();
        return new LegacyExport(new SheetData(out, outBps, hl), part.defaultInstrument(), title, warnings);
    }

    // ======================= 工具 =======================

    /** 四舍五入的 a / b（b &gt; 0，.5 向上）。 */
    private static long roundDiv(long a, long b) {
        return Math.floorDiv(2 * a + b, 2 * b);
    }

    /** a / b 四舍五入到 q 的整数倍。 */
    private static long roundToGrid(long a, long b, long q) {
        return Math.floorDiv(2 * a + q * b, 2 * q * b) * q;
    }

    private static long gcd(long a, long b) {
        a = Math.abs(a);
        b = Math.abs(b);
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return a;
    }
}
