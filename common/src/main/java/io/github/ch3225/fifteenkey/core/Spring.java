package io.github.ch3225.fifteenkey.core;

/** 界面动画用的弹簧：跟着目标走，约 0.2 秒停稳，有一点点过冲。 */
final class Spring {
    private static final double OMEGA = 30;
    private static final double ZETA = 0.75;
    private static final double STEP = 0.002;
    /** 一帧最多补算这么久，防止卡顿之后一下子跳过去。 */
    private static final double MAX_DT = 0.1;

    double at;
    private double speed;

    Spring(double at) {
        this.at = at;
    }

    void snap(double to) {
        at = to;
        speed = 0;
    }

    void tick(double dt, double goal) {
        for (double left = dt; left > 0; left -= STEP) {
            double h = Math.min(STEP, left);
            speed += (OMEGA * OMEGA * (goal - at) - 2 * ZETA * OMEGA * speed) * h;
            at += speed * h;
        }
    }

    /** 往 side（+1 / -1）方向踢一下；静止时最远顶出去约 v × 0.015。 */
    void kick(int side, double v) {
        speed = side * Math.max(side * speed, v);
    }

    /** 两帧之间过了多少秒。 */
    static double seconds(long now, long last) {
        return Math.max(0, Math.min(MAX_DT, (now - last) / 1e9));
    }
}
