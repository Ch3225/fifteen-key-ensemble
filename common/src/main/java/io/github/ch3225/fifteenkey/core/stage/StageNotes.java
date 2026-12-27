package io.github.ch3225.fifteenkey.core.stage;

import io.github.ch3225.fifteenkey.core.follow.FollowTrack;
import io.github.ch3225.fifteenkey.core.play.ClickTrack;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.Arrays;

/**
 * 一次播放里“此刻在响什么”，给琴台的动画用：发声端每起一个音、松开一个音各报一次，画的时候按时间算出高度和亮度。
 * 时间都是单调时钟的纳秒数。只在一个线程里用。
 *
 * <p>音条只跟主声部（决策 #28）：排在最前面的、此刻能出声的声部（有音、配了乐器、开着且音量不是 0）。
 * 音条对应哪些音和十五键界面里点“定位”之后一样（{@link FollowTrack#home}），中途转调时跟着换。
 * 小音符（{@link #part}）仍然每个声部都有。</p>
 */
public final class StageNotes {
    /** 琴台上的音条数，与十五键相同。 */
    public static final int BARS = 15;
    /** 音条弹起之后落回去要多久、松开后小音符还留多久（秒）。 */
    private static final double BAR_FALL = 0.38;
    private static final double BAR_RISE = 0.03;
    private static final double PART_FADE = 0.35;
    /** 按键编号 0 的 MIDI 音高；第 0 根音条最低、最高能放在哪个按键编号。 */
    private static final int MIDI_OFFSET = 21;
    private static final int LOWEST = 0;
    private static final int HIGHEST = 84;
    /** 15 根音条相对第 0 根的半音数。 */
    private static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    /** 十二个半音各落在大调音阶的第几级（升号音归到它下面那一级）。 */
    private static final int[] DEGREE = {0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6};

    private final long[] barAt = new long[BARS];
    private final boolean[] barHit = new boolean[BARS];
    private final int[] held;
    private final long[] onAt;
    private final long[] offAt;
    private final boolean[] partHit;
    /** 第 0 根音条的 MIDI 音高（主音）。 */
    private int base = 60;
    /** 主声部；−1 = 没有能出声的声部。 */
    private int lead = -1;
    private FollowTrack track;
    private int[] instruments = {};
    private PartMix mix = PartMix.DEFAULT;
    private Score score;
    /** 放到哪了（{@link #setTick}）；还没起奏时是 0。 */
    private double tick;

    public StageNotes(int parts) {
        held = new int[parts];
        onAt = new long[parts];
        offAt = new long[parts];
        partHit = new boolean[parts];
    }

    /** 拿到总谱之后、发声之前调用。instruments 与建播放计划时用的相同（负数 = 不演奏）。 */
    public void setScore(Score score, int[] instruments) {
        this.instruments = instruments;
        this.score = score;
        track = new FollowTrack(score);
        findLead();
    }

    public void setMix(PartMix mix) {
        this.mix = mix;
        findLead();
    }

    private void findLead() {
        lead = -1;
        for (int p = 0; track != null && lead < 0 && p < Math.min(instruments.length, track.partCount()); p++) {
            if (instruments[p] >= 0 && instruments[p] != ClickTrack.CLICK_INSTRUMENT && mix.gain(p) > 0 && track.hasNotes(p)) {
                lead = p;
            }
        }
    }

    /** 放到哪了（循环时是这一遍里的）：每帧发声之前调用，音条按这里的调和八度对应。 */
    public void setTick(double tick) {
        this.tick = tick;
        if (lead >= 0) {
            base = track.home(lead, tick, SCALE, LOWEST, HIGHEST).position() + MIDI_OFFSET;
        }
    }

    public int lead() {
        return lead;
    }

    /**
     * 这一小节里走到第几拍：整数部分 = 第几拍（0 = 重拍），小数部分 = 这一拍过了多少。一拍 = 拍号分母的时值，
     * 和节拍器打的拍子一样（{@link ClickTrack}）；弱起小节按整小节靠右对齐。还没拿到谱子、还没起奏（预备拍）时 −1。
     */
    public double beat() {
        if (score == null || tick <= 0) {
            return -1;
        }
        int t = (int) Math.floor(tick);
        TimeSigMap sigs = score.timeSigs();
        double unit = Score.PPQ * 4.0 / sigs.changeAtTick(t).den();
        return Math.max(0, (tick - sigs.metricStartTick(sigs.measureAt(t))) / unit);
    }

    /** 此刻每秒几拍（一拍的定义同 {@link #beat}）；还没拿到谱子时 0。 */
    public double beatsPerSecond() {
        if (score == null) {
            return 0;
        }
        int den = score.timeSigs().changeAtTick((int) Math.floor(tick)).den();
        return score.tempo().bpmAt(tick) / 60 * den / 4;
    }

    /** 音高落在哪根音条上：超出两个八度的按八度移进来。 */
    public int barOf(int midi) {
        int rel = midi - base;
        if (rel < 0) {
            rel = Math.floorMod(rel, 12);
        } else if (rel > 24) {
            rel = 12 + Math.floorMod(rel, 12);
        }
        return rel / 12 * 7 + DEGREE[rel % 12];
    }

    public void on(int part, int midi, long now) {
        if (part == lead) {
            int bar = barOf(midi);
            barAt[bar] = now;
            barHit[bar] = true;
        }
        if (part >= 0 && part < held.length) {
            held[part]++;
            onAt[part] = now;
            partHit[part] = true;
        }
    }

    public void off(int part, long now) {
        if (part >= 0 && part < held.length && held[part] > 0) {
            held[part]--;
            offAt[part] = now;
        }
    }

    /** 声音全部停掉：音条和小音符也一起收起来。 */
    public void clear() {
        Arrays.fill(barHit, false);
        Arrays.fill(partHit, false);
        Arrays.fill(held, 0);
    }

    /** 音条弹起的程度：0 = 落着，1 = 刚敲响。 */
    public float bar(int i, long now) {
        if (!barHit[i]) {
            return 0;
        }
        double t = seconds(barAt[i], now);
        if (t < BAR_RISE) {
            return (float) (t / BAR_RISE);
        }
        double k = 1 - (t - BAR_RISE) / BAR_FALL;
        return k <= 0 ? 0 : (float) (k * k);
    }

    /** 这个声部在不在响：响着的时候是 1，松开后很快退到 0。 */
    public float part(int p, long now) {
        if (p < 0 || p >= held.length || !partHit[p]) {
            return 0;
        }
        return held[p] > 0 ? 1 : (float) Math.max(0, 1 - seconds(offAt[p], now) / PART_FADE);
    }

    /** 这个声部最近一次起音之后过了多久（秒）；没响过时很大。 */
    public double sinceOn(int p, long now) {
        return p < 0 || p >= held.length || !partHit[p] ? 1e9 : seconds(onAt[p], now);
    }

    private static double seconds(long from, long now) {
        return Math.max(0, (now - from) / 1e9);
    }
}
