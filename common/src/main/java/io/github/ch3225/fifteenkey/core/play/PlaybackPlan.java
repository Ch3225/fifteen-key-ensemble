package io.github.ch3225.fifteenkey.core.play;

import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 播放计划：把总谱展开成按时间排序的“提示”（{@link Cue}，一个发声音符 = 一次起音 + 一次松开），秒数已按速度表换算。
 *
 * <ul>
 *   <li>音符来自 {@link ScoreTimeline#soundingNotes}（延音线已合并），秒数由 {@link io.github.ch3225.fifteenkey.core.score.TempoMap#secondsAt}
 *       换算，支持变速与渐变。</li>
 *   <li>{@code instrumentOfPart[i]} 是第 i 个声部用的乐器编号；{@code -1}（或任何负数）= 这个声部不演奏；
 *       数组比声部表短时，后面的声部都不演奏。乐器编号本身不在这里检查（音域外的音由发声端跳过）。</li>
 *   <li>排序：起音秒数 → 声部 → 音高 → 松开秒数；{@link Cue#id()} 就是排序后的下标（0, 1, 2, …）。</li>
 *   <li>长度 ≤ 0 的音（松开不晚于起音，正常乐谱里不会有）不进计划。</li>
 *   <li>{@link #durationSeconds()} = 全曲结束时刻（{@link Score#playEndTick()}：最后一个小节的末尾，含结尾的休止和不演奏的声部），
 *       不小于最后一个松开时刻。</li>
 * </ul>
 * 不可变，可在线程之间共享。
 */
public final class PlaybackPlan {
    /**
     * 一个提示。
     *
     * @param id         在计划中的下标
     * @param onSeconds  起音时刻（秒，从乐曲开头算）
     * @param offSeconds 松开时刻（秒），大于 onSeconds
     * @param part       声部下标
     * @param instrument 乐器编号（Music Maker 乐器表下标）
     * @param midi       MIDI 音高
     * @param velocity   力度 0..127
     */
    public record Cue(int id, double onSeconds, double offSeconds, int part, int instrument, int midi, int velocity) {
    }

    /** 空计划（长度 0）。 */
    public static final PlaybackPlan EMPTY = new PlaybackPlan(new Cue[0], 0);

    private static final Comparator<Cue> ON_ORDER = Comparator.comparingDouble(Cue::onSeconds)
            .thenComparingInt(Cue::part)
            .thenComparingInt(Cue::midi)
            .thenComparingDouble(Cue::offSeconds);

    private final Cue[] cues;
    /** 按松开时刻排序的提示下标（同一时刻按 id）。 */
    private final int[] offOrder;
    private final double duration;

    private PlaybackPlan(Cue[] cues, double duration) {
        this.cues = cues;
        this.duration = duration;
        Integer[] idx = new Integer[cues.length];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
        }
        Arrays.sort(idx, Comparator.<Integer>comparingDouble(i -> cues[i].offSeconds()).thenComparingInt(i -> i));
        offOrder = new int[idx.length];
        for (int i = 0; i < idx.length; i++) {
            offOrder[i] = idx[i];
        }
    }

    /**
     * 建计划。
     *
     * @param score            总谱
     * @param instrumentOfPart 每个声部的乐器编号；负数 = 不演奏；null 或比声部表短 = 其余声部不演奏
     */
    public static PlaybackPlan of(Score score, int[] instrumentOfPart) {
        Objects.requireNonNull(score, "score");
        int[] ins = instrumentOfPart == null ? new int[0] : instrumentOfPart;
        List<Part> parts = score.parts();
        List<Cue> list = new ArrayList<>();
        double lastOff = 0;
        for (int p = 0; p < parts.size() && p < ins.length; p++) {
            int instrument = ins[p];
            if (instrument < 0) {
                continue;
            }
            for (ScoreTimeline.SoundingNote n : ScoreTimeline.soundingNotes(parts.get(p), score.tempo())) {
                if (!(n.endSec() > n.startSec())) {
                    continue;
                }
                list.add(new Cue(0, n.startSec(), n.endSec(), p, instrument, n.midi(), n.velocity()));
                lastOff = Math.max(lastOff, n.endSec());
            }
        }
        list.sort(ON_ORDER);
        Cue[] arr = new Cue[list.size()];
        for (int i = 0; i < arr.length; i++) {
            Cue c = list.get(i);
            arr[i] = new Cue(i, c.onSeconds(), c.offSeconds(), c.part(), c.instrument(), c.midi(), c.velocity());
        }
        double end = Math.max(lastOff, score.tempo().secondsAt(score.playEndTick()));
        return new PlaybackPlan(arr, Math.max(0, end));
    }

    /** 全部提示（按起音排序，下标 = id）。 */
    public List<Cue> cues() {
        return List.of(cues);
    }

    /** 提示个数。 */
    public int size() {
        return cues.length;
    }

    /** 第 id 个提示。 */
    public Cue cue(int id) {
        return cues[id];
    }

    /** 全曲长度（秒）。 */
    public double durationSeconds() {
        return duration;
    }

    /** 起音时刻在 [fromSeconds, toSeconds) 内的提示个数（测试 / 自检用）。 */
    public int countOnsBetween(double fromSeconds, double toSeconds) {
        return Math.max(0, lowerBoundOn(toSeconds) - lowerBoundOn(fromSeconds));
    }

    // ---- 给 CuePlayer 用 ----

    /** 按松开排序的第 k 个提示的 id。 */
    int offAt(int k) {
        return offOrder[k];
    }

    /** 第一个起音 ≥ sec 的提示下标。 */
    int lowerBoundOn(double sec) {
        int lo = 0, hi = cues.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cues[mid].onSeconds() < sec) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** 按松开排序时第一个松开 ≥ sec 的位置。 */
    int lowerBoundOff(double sec) {
        int lo = 0, hi = offOrder.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cues[offOrder[mid]].offSeconds() < sec) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }
}
