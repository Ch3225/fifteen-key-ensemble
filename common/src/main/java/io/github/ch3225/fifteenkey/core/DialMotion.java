package io.github.ch3225.fifteenkey.core;

/**
 * 调式表盘的动画：指针像挂在弹簧上一样转到目标，转到头时顶一下再弹回来，边界跟着闪一下。
 * 只影响画面，音高在操作的那一刻就已经变了。
 *
 * <p>位置的单位是半音（与 {@link FifteenKeyboard} 的 pos 相同，但可以是小数）。每帧画之前调用一次 {@link #tick}。</p>
 */
final class DialMotion {
    /** 撞到头那一下的速度（半音/秒）。边界线离最后一个刻度半格，顶过去的幅度要小于它。 */
    private static final double HIT_SPEED = 17;
    /** 按住继续往外拧时，指针最多被带过去多少（半音）。 */
    private static final double MAX_LEAN = 0.2;
    /** 离边界还有这么多个半音时，边界开始出现。 */
    private static final double LIMIT_VISIBLE = 6;
    private static final double LIMIT_FADE_SECONDS = 0.06;

    final LimitBump bump = new LimitBump();
    private int low;
    private int high;
    private final Spring needle;
    private double highShown;
    private double lowShown;
    private boolean started;
    private long last;

    DialMotion(int low, int high, int start) {
        this.needle = new Spring(start);
        setLimits(low, high);
    }

    /** 换上下限（开关“超出音域”时）。 */
    void setLimits(int low, int high) {
        this.low = low;
        this.high = high;
    }

    /** 整八度移动：指针方向不变，不转圈。 */
    void shift(int semitones) {
        needle.at += semitones;
    }

    void tick(long now, int target) {
        double dt = started ? Spring.seconds(now, last) : 0;
        last = now;
        int side = bump.arrive(dt, Math.abs(target - needle.at) < 0.15);
        if (side != 0) {
            needle.kick(side, HIT_SPEED);
        }
        needle.tick(dt, target + bump.lean() * MAX_LEAN);
        double k = started ? 1 - Math.exp(-dt / LIMIT_FADE_SECONDS) : 1;
        highShown += (nearness(high - needle.at) - highShown) * k;
        lowShown += (nearness(needle.at - low) - lowShown) * k;
        started = true;
    }

    private static double nearness(double stepsLeft) {
        return Math.max(0, Math.min(1, 1 - stepsLeft / LIMIT_VISIBLE));
    }

    double at() {
        return needle.at;
    }

    /** 边界的不透明度 0..1。 */
    float limitAlpha(boolean upper) {
        return (float) (upper ? highShown : lowShown);
    }
}
