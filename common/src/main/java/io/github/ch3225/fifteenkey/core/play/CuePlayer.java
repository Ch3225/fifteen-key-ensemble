package io.github.ch3225.fifteenkey.core.play;

import java.util.Objects;

/**
 * 按调用方给的时钟走一份 {@link PlaybackPlan}：每次 {@link #advance} 把到时的松开 / 起音按时间顺序交给 {@link NoteSink}。
 *
 * <ul>
 *   <li>时钟：秒，从乐曲开头算，由调用方给（游戏里是本地单调时钟换算的乐曲位置）。时间往回走时 advance 什么都不做。</li>
 *   <li>{@code advance(now)} 发出所有时刻 ≤ now、还没发过的事件；同一时刻先松开后起音（同音高的连续音不会被吞掉），
 *       同时刻的起音按计划顺序（声部、音高），同时刻的松开按 id。</li>
 *   <li>{@link #seek}：从某个位置开始。起音早于该位置的音不补发（不会“迟到地”响起来），起音恰好在该位置的音会发。
 *       只能在没有音在响的时候调用（新建之后、{@link #stop} 之后），否则抛 {@link IllegalStateException}。</li>
 *   <li>{@link #stop}：松开所有正在响的音（按 id 顺序），之后 advance 不再发声，直到下一次 seek。</li>
 *   <li>{@link #isFinished}：已 stop，或（不循环时）now 已到全曲长度。结束时还没松开的音由调用方 {@code advance(now)} 或 {@code stop} 松开。</li>
 *   <li><b>循环</b>（{@link #setLoop}）：时钟不回绕，一直往前走；第 k 遍（k = ⌊now / 循环长度⌋）里的位置 = now − k × 循环长度。
 *       每一遍都从头调度全部提示（<b>按遍调度</b>）。因为循环长度 ≥ 全曲长度，而全曲长度不小于最后一个松开时刻，
 *       所以<b>任何音都在本遍结束前松开，没有音会跨过循环点</b>，也就不存在“被截断”的音：结尾处响着的音自然松开，
 *       下一遍在 k × 循环长度 那一刻起音（同一时刻先松开后起音）。循环时 {@code isFinished} 永远只在 stop 之后为真。
 *       循环长度由调用方定（服务端和各客户端用同样的 tick 数 / 20），所以每个客户端的重新起奏是同一时刻，晚进来的人也落在正确的遍和位置上。</li>
 * </ul>
 * 新建时的位置是 0（相当于 seek(0)）。不是线程安全的。
 */
public final class CuePlayer {
    private final PlaybackPlan plan;
    private final boolean[] sounding;
    private int soundingCount;
    /** 下一个要起音的提示（按起音排序的下标 = id）。 */
    private int nextOn;
    /** 下一个要松开的位置（按松开排序）。 */
    private int nextOff;
    private double position;
    private boolean stopped;
    /** 循环长度（秒）；0 = 不循环。 */
    private double loopSeconds;
    /** 当前是第几遍（不循环时恒为 0）。 */
    private long pass;

    public CuePlayer(PlaybackPlan plan) {
        this.plan = Objects.requireNonNull(plan, "plan");
        this.sounding = new boolean[plan.size()];
        seek(0);
    }

    public PlaybackPlan plan() {
        return plan;
    }

    /**
     * 设置循环长度（秒，0 = 不循环）。必须不小于全曲长度（否则有音会跨过循环点），并且只能在没有音在响时调用；
     * 之后要再 {@link #seek} 一次才从新的设置起算。
     */
    public void setLoop(double loopSeconds) {
        if (soundingCount > 0) {
            throw new IllegalStateException("setLoop while " + soundingCount + " notes are sounding; stop first");
        }
        if (Double.isNaN(loopSeconds) || loopSeconds < 0) {
            throw new IllegalArgumentException("loopSeconds=" + loopSeconds);
        }
        if (loopSeconds > 0 && loopSeconds + 1e-6 < plan.durationSeconds()) {
            throw new IllegalArgumentException("loop " + loopSeconds + " s is shorter than the piece (" + plan.durationSeconds() + " s)");
        }
        this.loopSeconds = loopSeconds;
    }

    /**
     * 播放中改循环设置而不打断声音（可以有音在响）：把时钟折回当前这一遍之内（位置 = 原位置 − 当前遍 × 原循环长度，之后从第 0 遍起算），
     * 再换成新的循环长度（0 = 不循环：把当前这一遍放完就结束）。已调度到哪里不变，所以正在响的音照常松开、下一个音照常起音。
     * 调用方自己的时钟要同样减掉 {@link #pass()} × 原循环长度（在调用本方法之前取）。
     */
    public void rebaseLoop(double newLoopSeconds) {
        if (Double.isNaN(newLoopSeconds) || newLoopSeconds < 0
                || (newLoopSeconds > 0 && newLoopSeconds + 1e-6 < plan.durationSeconds())) {
            throw new IllegalArgumentException("loopSeconds=" + newLoopSeconds + " for a " + plan.durationSeconds() + " s piece");
        }
        position -= pass * loopSeconds;
        pass = 0;
        loopSeconds = newLoopSeconds;
    }

    /** 循环长度（秒），0 = 不循环。 */
    public double loopSeconds() {
        return loopSeconds;
    }

    /** 从 seconds 处开始（见类说明）。循环时 seconds 可以超过一遍的长度，落在对应的那一遍里。 */
    public void seek(double seconds) {
        if (soundingCount > 0) {
            throw new IllegalStateException("seek while " + soundingCount + " notes are sounding; stop first");
        }
        double s = Double.isNaN(seconds) ? 0 : seconds;
        pass = loopSeconds > 0 && s >= 0 ? (long) Math.floor(s / loopSeconds) : 0;
        double local = s - pass * loopSeconds;
        nextOn = plan.lowerBoundOn(local);
        nextOff = plan.lowerBoundOff(local);
        position = s;
        stopped = false;
    }

    /** 走到 nowSeconds，发出期间到时的松开 / 起音；循环时跨过循环点就把本遍剩下的发完、下一遍从头来。 */
    public void advance(double nowSeconds, NoteSink sink) {
        if (stopped || !(nowSeconds >= position)) {
            return;
        }
        if (loopSeconds > 0) {
            while (nowSeconds >= (pass + 1) * loopSeconds) {
                drain(Double.POSITIVE_INFINITY, sink); // 本遍剩下的全部（都在全曲长度内，所以都在循环点之前）
                pass++;
                nextOn = 0;
                nextOff = 0;
            }
        }
        drain(nowSeconds - pass * loopSeconds, sink);
        position = nowSeconds;
    }

    /** 发出本遍里时刻 ≤ local 的事件。 */
    private void drain(double local, NoteSink sink) {
        int n = plan.size();
        while (nextOn < n || nextOff < n) {
            double tOff = nextOff < n ? plan.cue(plan.offAt(nextOff)).offSeconds() : Double.POSITIVE_INFINITY;
            double tOn = nextOn < n ? plan.cue(nextOn).onSeconds() : Double.POSITIVE_INFINITY;
            if (tOff <= tOn) {
                if (tOff > local) {
                    break;
                }
                int id = plan.offAt(nextOff++);
                if (sounding[id]) {
                    sounding[id] = false;
                    soundingCount--;
                    sink.noteOff(id);
                }
            } else {
                if (tOn > local) {
                    break;
                }
                PlaybackPlan.Cue c = plan.cue(nextOn++);
                sounding[c.id()] = true;
                soundingCount++;
                sink.noteOn(c.id(), c.part(), c.instrument(), c.midi(), c.velocity());
            }
        }
    }

    /** 松开所有正在响的音；之后不再发声，直到下一次 seek。 */
    public void stop(NoteSink sink) {
        if (soundingCount > 0) {
            for (int id = 0; id < sounding.length; id++) {
                if (sounding[id]) {
                    sounding[id] = false;
                    sink.noteOff(id);
                }
            }
            soundingCount = 0;
        }
        stopped = true;
    }

    /** 已 stop，或（不循环时）nowSeconds 已到全曲长度。循环时只有 stop 之后才算结束。 */
    public boolean isFinished(double nowSeconds) {
        return stopped || (loopSeconds <= 0 && nowSeconds >= plan.durationSeconds());
    }

    /** 正在响的音数。 */
    public int soundingCount() {
        return soundingCount;
    }

    /** 最近一次 advance / seek 的位置（秒；循环时是不回绕的时钟位置）。 */
    public double position() {
        return position;
    }

    /** 当前是第几遍（从 0 起；不循环时恒为 0）。 */
    public long pass() {
        return pass;
    }
}
