package io.github.ch3225.fifteenkey.core.play;

/**
 * 循环与暂停用的 tick 计算（服务端和测试共用，纯 Java）。
 *
 * <p>循环长度 = 全曲长度向上取整到服务端 tick（{@link #lengthTicks}），服务端按 tick 计时、客户端按秒（tick / 20），
 * 两边用同一个整数，所以每一遍的起点在所有客户端上是同一时刻。服务端进度用 {@link #positionTicks} 折回一遍之内。</p>
 */
public final class LoopMath {
    private LoopMath() {
    }

    /** 全曲长度（秒）对应的 tick 数：向上取整，至少 1（容差 1e-9 避免浮点误差多进一格）。 */
    public static long lengthTicks(double durationSeconds) {
        return Math.max(1, (long) Math.ceil(durationSeconds * 20 - 1e-9));
    }

    /**
     * 一遍之内的位置（tick）。loopTicks &lt;= 0（不循环）或 ticks &lt; 0（还没起奏的预备期）时原样返回；
     * 否则 ticks 对 loopTicks 取模（落在 [0, loopTicks)）。
     */
    public static long positionTicks(long ticks, long loopTicks) {
        if (loopTicks <= 0 || ticks < 0) {
            return ticks;
        }
        return ticks % loopTicks;
    }

    /** 已经播完了第几遍（从 0 起）；不循环或还没起奏时 0。 */
    public static long passOf(long ticks, long loopTicks) {
        if (loopTicks <= 0 || ticks < 0) {
            return 0;
        }
        return ticks / loopTicks;
    }
}
