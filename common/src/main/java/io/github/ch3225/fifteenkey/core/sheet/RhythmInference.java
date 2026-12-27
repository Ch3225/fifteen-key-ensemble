package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 从无拍号的网格乐谱推断 {@link RhythmGrid}（启发式，结果可被手动覆盖）。
 *
 * <h2>算法</h2>
 * <ol>
 *   <li>取所有不同的起始格，计算相邻起始间隔（IOI），出现次数最多的正间隔记为 g
 *       （并列取较小者）。起始少于 2 个时用最常见音长作 g。</li>
 *   <li>候选 slotsPerBeat ∈ {g, 2g, 3g, 4g}，逐个打分：
 *     <ul>
 *       <li>+ 主脉冲对齐度：落在 g 的整数倍上的起始中，同时落在拍点或半拍点上的比例（0..1）。
 *           只统计 g 网格上的起始，避免更细的切分（如附点节奏中的十六分）
 *           让较小的候选白白得分；若没有起始在 g 网格上则统计全部起始；</li>
 *       <li>+0.5 若最常见音长恰为四分或八分音符；</li>
 *       <li>−2 × 平均十六分量化误差（起始与音长换算成十六分后离整数的平均距离，0..0.5）；</li>
 *       <li>+0.3 若 hl 已设置且 hl / 候选 ∈ {2,3,4}（与编辑器高亮的小节感一致）。</li>
 *     </ul>
 *     取最高分；并列时依次取：量化误差更小 → 2g → 更小的候选。
 *     说明：只看起始比例时 g 与 2g 往往同分，此时偏向 2g，即把最常见间隔当作八分音符，
 *     这是简单旋律最常见的情形。</li>
 *   <li>拍号：若 hl 已设置（≠12）、能被 slotsPerBeat 整除且商 ∈ {2,3,4}，用该商作 x/4；否则 4/4。
 *       6/8 无法自动推断，只能手动指定。</li>
 * </ol>
 */
public final class RhythmInference {
    private RhythmInference() {
    }

    /** 推断节奏网格。空谱返回 (4, 4/4)。 */
    public static RhythmGrid infer(SheetData sheet) {
        int spb = inferSlotsPerBeat(sheet);
        return new RhythmGrid(spb, inferTimeSignature(sheet, spb));
    }

    /** 推断每四分音符的格数。 */
    public static int inferSlotsPerBeat(SheetData sheet) {
        List<SheetNote> notes = sheet.notes();
        if (notes.isEmpty()) return 4;
        TreeSet<Integer> onsets = new TreeSet<>();
        for (SheetNote n : notes) onsets.add(n.time());
        List<Integer> iois = new ArrayList<>();
        Integer prev = null;
        for (int t : onsets) {
            if (prev != null) iois.add(t - prev);
            prev = t;
        }
        List<Integer> lengths = new ArrayList<>();
        for (SheetNote n : notes) lengths.add(n.length());
        int g = iois.isEmpty() ? mode(lengths) : mode(iois);
        g = Math.max(1, g);

        int best = -1;
        double bestScore = 0, bestErr = 0;
        for (int k = 1; k <= 4; k++) {
            int cand = g * k;
            double err = quantizeError(notes, cand);
            double score = score(sheet, onsets, lengths, g, cand, err);
            if (best < 0 || better(score, err, cand, bestScore, bestErr, best, g)) {
                best = cand;
                bestScore = score;
                bestErr = err;
            }
        }
        return best;
    }

    /** 根据 hl 推断拍号。 */
    public static TimeSignature inferTimeSignature(SheetData sheet, int slotsPerBeat) {
        int beats = beatsFromHighlight(sheet, slotsPerBeat);
        return beats > 0 ? TimeSignature.ofQuarterBeats(beats) : TimeSignature.FOUR_FOUR;
    }

    private static int beatsFromHighlight(SheetData sheet, int spb) {
        if (!sheet.hasCustomHighlight()) return -1;
        int hl = sheet.highlightInterval();
        if (hl % spb != 0) return -1;
        int beats = hl / spb;
        return beats >= 2 && beats <= 4 ? beats : -1;
    }

    /** 候选打分（包内可见以便测试）。 */
    static double score(SheetData sheet, TreeSet<Integer> onsets, List<Integer> lengths, int g, int cand, double err) {
        int pulse = 0, aligned = 0, alignedAll = 0;
        for (int t : onsets) {
            boolean half = (2L * t) % cand == 0;
            if (half) alignedAll++;
            if (t % g == 0) {
                pulse++;
                if (half) aligned++;
            }
        }
        double s = pulse > 0 ? (double) aligned / pulse : (double) alignedAll / onsets.size();
        int modeLen = mode(lengths);
        if (modeLen == cand || 2 * modeLen == cand) s += 0.5;
        s -= 2 * err;
        if (beatsFromHighlight(sheet, cand) > 0) s += 0.3;
        return s;
    }

    private static boolean better(double s, double err, int cand, double bs, double berr, int bcand, int g) {
        final double eps = 1e-9;
        if (s > bs + eps) return true;
        if (s < bs - eps) return false;
        if (err < berr - eps) return true;
        if (err > berr + eps) return false;
        if (cand == 2 * g) return true;
        if (bcand == 2 * g) return false;
        return cand < bcand;
    }

    /** 起始格与音长换算成十六分后的平均量化误差（0..0.5）。 */
    static double quantizeError(List<SheetNote> notes, int cand) {
        double sum = 0;
        for (SheetNote n : notes) {
            sum += fracErr(n.time() * 4.0 / cand) + fracErr(n.length() * 4.0 / cand);
        }
        return sum / (2.0 * notes.size());
    }

    private static double fracErr(double x) {
        return Math.abs(x - Math.rint(x));
    }

    /** 众数；并列取较小值。 */
    static int mode(List<Integer> values) {
        Map<Integer, Integer> cnt = new HashMap<>();
        for (int v : values) if (v > 0) cnt.merge(v, 1, Integer::sum);
        int best = 1, bestC = 0;
        for (var e : cnt.entrySet()) {
            int v = e.getKey(), c = e.getValue();
            if (c > bestC || (c == bestC && v < best)) {
                best = v;
                bestC = c;
            }
        }
        return best;
    }
}
