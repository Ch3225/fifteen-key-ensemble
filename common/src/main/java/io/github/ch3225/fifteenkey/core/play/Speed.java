package io.github.ch3225.fifteenkey.core.play;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TempoMap;

import java.util.ArrayList;
import java.util.List;

/**
 * 合奏音乐盒的播放速度（决策 #65）。
 *
 * <p>速度用“开头的 BPM”这一个整数表示：{@code 0} = 照谱子自己的速度；其它值 = 把开头的速度改成这么多，
 * 谱子里各处的速度（变速、渐变）按同一比例变。</p>
 *
 * <p>调速不是在各处的时钟上乘倍率，而是由 {@link #apply} 给出一份<b>改过速度表的总谱</b>：服务端的时长、循环长度、
 * 按小节跳转、开头的空小节，客户端的发声、翻页、跟弹的提示和判定窗口，都照这份总谱算，所以处处一致。
 * 音符、拍号、调号都不变，同一个 tick 还是同一个音乐位置。</p>
 */
public final class Speed {
    /** 界面上 − / + 一格（落在它的倍数上）；按住 Shift 时一格 {@link #FINE_STEP}。 */
    public static final int STEP = 4;
    public static final int FINE_STEP = 1;
    /** 能调到原速的百分之几。 */
    public static final int MIN_PERCENT = 50;
    public static final int MAX_PERCENT = 200;

    private Speed() {
    }

    /** 谱子自己的开头速度（BPM，四舍五入，至少 1）。 */
    public static int defaultBpm(Score score) {
        return Math.max(1, (int) Math.round(score.tempo().initialBpm100() / 100.0));
    }

    /** 能调到的最慢的 BPM。 */
    public static int minBpm(Score score) {
        return Math.max(1, (defaultBpm(score) * MIN_PERCENT + 99) / 100);
    }

    /** 能调到的最快的 BPM。 */
    public static int maxBpm(Score score) {
        return Math.max(minBpm(score), defaultBpm(score) * MAX_PERCENT / 100);
    }

    /** 实际的开头速度（BPM）：bpm 是 0 时就是原速。 */
    public static int effectiveBpm(Score score, int bpm) {
        return bpm <= 0 ? defaultBpm(score) : bpm;
    }

    /** 把一个存着的、或者网络上来的值规整好：超出范围的夹回去；等于原速的记成 0。 */
    public static int normalize(Score score, int bpm) {
        if (bpm <= 0) {
            return 0;
        }
        int clamped = Math.max(minBpm(score), Math.min(maxBpm(score), bpm));
        return clamped == defaultBpm(score) ? 0 : clamped;
    }

    /**
     * 点一下 −（direction &lt; 0）或 +（direction &gt; 0）之后的值。
     * 粗调落在 {@link #STEP} 的倍数上，并且路过原速时在原速停一下（原速不一定是 4 的倍数）；细调一次 {@link #FINE_STEP}。
     * 结果夹在范围内，等于原速时是 0。
     */
    public static int step(Score score, int bpm, int direction, boolean fine) {
        int def = defaultBpm(score);
        int cur = effectiveBpm(score, normalize(score, bpm));
        if (direction == 0) {
            return normalize(score, cur);
        }
        int next;
        if (fine) {
            next = cur + (direction > 0 ? FINE_STEP : -FINE_STEP);
        } else if (direction > 0) {
            next = (cur / STEP + 1) * STEP;
            if (cur < def && next > def) {
                next = def;
            }
        } else {
            next = (cur - 1) / STEP * STEP;
            if (cur > def && next < def) {
                next = def;
            }
        }
        return normalize(score, Math.max(1, next));
    }

    /** 比原速慢（跟着弹全中也不给奖励，和练习模式一样）。 */
    public static boolean slowed(Score score, int bpm) {
        int n = normalize(score, bpm);
        return n != 0 && n < defaultBpm(score);
    }

    /** 改过速度的总谱；bpm 规整后是 0（原速）时返回 score 本身。 */
    public static Score apply(Score score, int bpm) {
        int n = normalize(score, bpm);
        if (n == 0) {
            return score;
        }
        TempoMap t = score.tempo();
        double ratio = n * 100.0 / t.initialBpm100();
        List<TempoMap.Point> points = new ArrayList<>();
        for (TempoMap.Point p : t.points()) {
            points.add(new TempoMap.Point(p.tick(), scale(p.bpm100(), ratio)));
        }
        List<TempoMap.Ramp> ramps = new ArrayList<>();
        for (TempoMap.Ramp r : t.ramps()) {
            ramps.add(new TempoMap.Ramp(r.tick(), r.endTick(), scale(r.bpm0x100(), ratio), scale(r.bpm1x100(), ratio)));
        }
        TempoMap scaled = points.isEmpty() && ramps.isEmpty() ? TempoMap.constant(n * 100) : new TempoMap(points, ramps);
        return new Score(score.meta(), scaled, score.timeSigs(), score.keySigs(), score.parts());
    }

    private static int scale(int bpm100, double ratio) {
        return (int) Math.max(1, Math.round(bpm100 * ratio));
    }
}
