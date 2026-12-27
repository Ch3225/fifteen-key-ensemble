package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 速度表：速度点（之后保持恒速）+ 线性渐变段（bpm 随 tick 线性变化）。bpm 以 ×100 的整数存储。
 *
 * <ul>
 *   <li>第一个变化之前沿用它的起始速度；空表为 120 bpm。</li>
 *   <li>渐变段 [tick, endTick) 内 bpm(t) = bpm0 + (bpm1 − bpm0)(t − tick)/(endTick − tick)，
 *       结束后保持 bpm1，直到下一个速度点/渐变段。</li>
 *   <li>同一 tick 不能有两个变化；速度点、渐变段不能落在另一渐变段内部（可以恰好在其 endTick）。</li>
 * </ul>
 * 秒数按分段精确积分：恒速段 Δs = Δt·60/(PPQ·bpm)；渐变段 Δs = 60/(PPQ·k)·ln(bpm(t)/bpm0)，
 * k 为每 tick 的 bpm 变化量（写成 log1p(x)/x 的形式，k≈0 时也稳定）。反函数用 expm1 的闭式解。
 * tick 或秒为负时按初始速度外推。不可变；构造时校验，非法抛 {@link IllegalArgumentException}。
 */
public final class TempoMap {
    /** 空表的默认速度 120 bpm。 */
    public static final int DEFAULT_BPM100 = 12000;

    /** 速度点：从 tick 起恒速 bpm100/100。 */
    public record Point(int tick, int bpm100) {
    }

    /** 渐变段：[tick, endTick) 内从 bpm0x100 线性变到 bpm1x100。 */
    public record Ramp(int tick, int endTick, int bpm0x100, int bpm1x100) {
    }

    private final List<Point> points;
    private final List<Ramp> ramps;
    private final int initialBpm100;
    // 规范化分段（起点升序，首段从 0 开始，末段延伸到无穷）
    private final double[] segStart;
    private final double[] segEnd;
    private final double[] segBpm0;
    private final double[] segBpm1;
    private final double[] segSec0;

    public TempoMap(List<Point> points, List<Ramp> ramps) {
        List<Point> ps = new ArrayList<>(points);
        List<Ramp> rs = new ArrayList<>(ramps);
        ps.sort(Comparator.comparingInt(Point::tick));
        rs.sort(Comparator.comparingInt(Ramp::tick));
        for (Point p : ps) {
            if (p.tick() < 0) throw new IllegalArgumentException("tempo point at negative tick " + p.tick());
            if (p.bpm100() <= 0) throw new IllegalArgumentException("tempo must be positive: " + p.bpm100());
        }
        for (Ramp r : rs) {
            if (r.tick() < 0) throw new IllegalArgumentException("tempo ramp at negative tick " + r.tick());
            if (r.endTick() <= r.tick()) throw new IllegalArgumentException("empty tempo ramp at tick " + r.tick());
            if (r.bpm0x100() <= 0 || r.bpm1x100() <= 0) {
                throw new IllegalArgumentException("tempo must be positive in ramp at tick " + r.tick());
            }
        }
        this.points = List.copyOf(ps);
        this.ramps = List.copyOf(rs);

        // 合并成变化序列 {tick, end, b0, b1}；速度点的 end = tick
        int n = ps.size() + rs.size();
        int[][] ch = new int[n][];
        int i = 0;
        for (Point p : ps) ch[i++] = new int[]{p.tick(), p.tick(), p.bpm100(), p.bpm100()};
        for (Ramp r : rs) ch[i++] = new int[]{r.tick(), r.endTick(), r.bpm0x100(), r.bpm1x100()};
        Arrays.sort(ch, Comparator.comparingInt(a -> a[0]));
        for (int k = 1; k < n; k++) {
            if (ch[k][0] == ch[k - 1][0]) {
                throw new IllegalArgumentException("two tempo changes at tick " + ch[k][0]);
            }
            if (ch[k][0] < ch[k - 1][1]) {
                throw new IllegalArgumentException("tempo change at tick " + ch[k][0]
                        + " inside ramp ending at " + ch[k - 1][1]);
            }
        }
        this.initialBpm100 = n == 0 ? DEFAULT_BPM100 : ch[0][2];

        List<double[]> segs = new ArrayList<>();
        final double inf = Double.POSITIVE_INFINITY;
        if (n == 0) {
            double b = DEFAULT_BPM100 / 100.0;
            segs.add(new double[]{0, inf, b, b});
        } else {
            if (ch[0][0] > 0) {
                double b = ch[0][2] / 100.0;
                segs.add(new double[]{0, ch[0][0], b, b});
            }
            for (int k = 0; k < n; k++) {
                int[] c = ch[k];
                double next = k + 1 < n ? ch[k + 1][0] : inf;
                if (c[1] > c[0]) {
                    segs.add(new double[]{c[0], c[1], c[2] / 100.0, c[3] / 100.0});
                    if (next > c[1]) segs.add(new double[]{c[1], next, c[3] / 100.0, c[3] / 100.0});
                } else {
                    segs.add(new double[]{c[0], next, c[2] / 100.0, c[2] / 100.0});
                }
            }
        }
        int m = segs.size();
        segStart = new double[m];
        segEnd = new double[m];
        segBpm0 = new double[m];
        segBpm1 = new double[m];
        segSec0 = new double[m];
        for (int j = 0; j < m; j++) {
            double[] s = segs.get(j);
            segStart[j] = s[0];
            segEnd[j] = s[1];
            segBpm0[j] = s[2];
            segBpm1[j] = s[3];
            if (j > 0) segSec0[j] = segSec0[j - 1] + segSeconds(j - 1, segEnd[j - 1] - segStart[j - 1]);
        }
    }

    /** 恒速表。 */
    public static TempoMap constant(int bpm100) {
        return new TempoMap(List.of(new Point(0, bpm100)), List.of());
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 速度点（按 tick 升序）。 */
    public List<Point> points() {
        return points;
    }

    /** 渐变段（按 tick 升序）。 */
    public List<Ramp> ramps() {
        return ramps;
    }

    /** tick 0 处的速度 ×100。 */
    public int initialBpm100() {
        return initialBpm100;
    }

    /** 全曲是否恒速（没有任何实际的速度变化）。 */
    public boolean isConstant() {
        for (int j = 0; j < segStart.length; j++) {
            if (segBpm0[j] != segBpm0[0] || segBpm1[j] != segBpm0[0]) return false;
        }
        return true;
    }

    /** 该 tick 处的 bpm。 */
    public double bpmAt(double tick) {
        if (tick < segStart[0]) return segBpm0[0];
        int j = segmentOfTick(tick);
        if (segBpm0[j] == segBpm1[j]) return segBpm0[j];
        return segBpm0[j] + (segBpm1[j] - segBpm0[j]) * (tick - segStart[j]) / (segEnd[j] - segStart[j]);
    }

    /** 从 tick 0 到该 tick 的秒数（精确积分）。 */
    public double secondsAt(double tick) {
        if (tick < segStart[0]) return (tick - segStart[0]) * 60.0 / (Score.PPQ * segBpm0[0]);
        int j = segmentOfTick(tick);
        return segSec0[j] + segSeconds(j, tick - segStart[j]);
    }

    /** {@link #secondsAt} 的反函数（单调递增），返回可能带小数的 tick。 */
    public double tickAtSeconds(double sec) {
        if (sec < 0) return segStart[0] + sec * Score.PPQ * segBpm0[0] / 60.0;
        int j = segmentOfSeconds(sec);
        double ds = sec - segSec0[j];
        double b0 = segBpm0[j];
        double base = ds * Score.PPQ * b0 / 60.0;
        double dt;
        if (segBpm1[j] == b0) {
            dt = base;
        } else {
            double k = (segBpm1[j] - b0) / (segEnd[j] - segStart[j]);
            dt = base * expm1OverY(ds * Score.PPQ * k / 60.0);
        }
        return Math.min(segStart[j] + dt, segEnd[j]);
    }

    /** 第 j 段内从段首走 dt tick 所需秒数。 */
    private double segSeconds(int j, double dt) {
        double b0 = segBpm0[j];
        double base = dt * 60.0 / (Score.PPQ * b0);
        if (segBpm1[j] == b0) return base;
        double k = (segBpm1[j] - b0) / (segEnd[j] - segStart[j]);
        return base * log1pOverX(k * dt / b0);
    }

    private static double log1pOverX(double x) {
        if (Math.abs(x) < 1e-6) return 1 - x / 2 + x * x / 3;
        return Math.log1p(x) / x;
    }

    private static double expm1OverY(double y) {
        if (Math.abs(y) < 1e-6) return 1 + y / 2 + y * y / 6;
        return Math.expm1(y) / y;
    }

    /** 最后一个 segStart ≤ tick 的段。 */
    private int segmentOfTick(double tick) {
        int lo = 0, hi = segStart.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (segStart[mid] <= tick) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** 最后一个 segSec0 ≤ sec 的段。 */
    private int segmentOfSeconds(double sec) {
        int lo = 0, hi = segSec0.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (segSec0[mid] <= sec) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof TempoMap t && points.equals(t.points) && ramps.equals(t.ramps);
    }

    @Override
    public int hashCode() {
        return Objects.hash(points, ramps);
    }

    @Override
    public String toString() {
        return "TempoMap" + points + ramps;
    }

    /** 逐个添加变化，最后 {@link #build()}。 */
    public static final class Builder {
        private final List<Point> points = new ArrayList<>();
        private final List<Ramp> ramps = new ArrayList<>();

        private Builder() {
        }

        public Builder point(int tick, int bpm100) {
            points.add(new Point(tick, bpm100));
            return this;
        }

        public Builder ramp(int tick, int endTick, int bpm0x100, int bpm1x100) {
            ramps.add(new Ramp(tick, endTick, bpm0x100, bpm1x100));
            return this;
        }

        public TempoMap build() {
            return new TempoMap(points, ramps);
        }
    }
}
