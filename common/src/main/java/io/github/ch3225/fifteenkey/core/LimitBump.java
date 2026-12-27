package io.github.ch3225.fifteenkey.core;

/**
 * "到头了，拨不动"的状态，表盘指针和琴键条上的范围框共用：
 * 撞上时顶一下（{@link #arrive}）并闪一下（{@link #flash}），按住继续往外拨时斜着绷住（{@link #lean}），松手弹回。
 * side = +1 上限，-1 下限。
 */
final class LimitBump {
    private static final double FLASH_SECONDS = 0.35;

    /** 还没撞上的那一下，0 = 没有。画面上真正到头时才触发。 */
    private int pending;
    private double lean;
    private int flashSide;
    private double flash;

    /** 开始往边界外拨。 */
    void hit(int side) {
        pending = side;
    }

    /** 超出边界多少格（上限外为正，下限外为负，0 = 没超出或已松手）。 */
    void push(int over) {
        lean = Math.signum(over) * (1 - Math.exp(-Math.abs(over) / 2.0));
    }

    /** 被带过去的程度，-1..1。 */
    double lean() {
        return lean;
    }

    /** 每帧调用一次。near = 画面上已经走到头。返回这一帧撞上的那一侧，0 = 没撞。 */
    int arrive(double dt, boolean near) {
        flash = Math.max(0, flash - dt / FLASH_SECONDS);
        if (pending == 0 || !near) {
            return 0;
        }
        int side = pending;
        pending = 0;
        flashSide = side;
        flash = 1;
        return side;
    }

    /** 闪光 0..1。 */
    float flash(int side) {
        return flashSide == side ? (float) (flash * flash) : 0;
    }
}
