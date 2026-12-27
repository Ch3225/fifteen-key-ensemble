package io.github.ch3225.fifteenkey.core.stage;

/**
 * 一个琴台自己的画面状态（跨多次播放保留）：乐器转到哪了、谱子翻到哪一页、齿轮转到哪了、灯多亮。
 * 每帧先 {@link #update} 再画。
 */
public final class StageView {
    /** 摊开的两页一共几小节；放到下一个两页时翻一次。 */
    public static final int MEASURES_PER_SPREAD = 4;
    /** 翻一页用多久（秒）。 */
    private static final double FLIP_SECONDS = 1.0;
    /** 播放时乐器绕琴台转的角速度（弧度 / 秒）；停下时慢慢停住。 */
    private static final double TURN_SPEED = 0.35;
    /** 齿轮一拍走一个齿（八个齿）。 */
    private static final double TOOTH = Math.PI / 4;
    /** 齿轮跟着拍子一冲一冲的程度：0 = 匀速，1 = 两拍中间停住。 */
    private static final double SURGE = 0.8;
    /** 还没起奏（预备拍）、不知道速度时，齿轮按每秒几拍转。 */
    private static final double LEAD_IN_BEATS = 2;
    /** 播放时两拍之间灯留多亮。 */
    private static final float LAMP_REST = 0.3f;
    /** 播完时灯快闪：亮几下、一亮或一灭多久（秒）；最后一下亮完用多久暗下去。 */
    private static final int FLASHES = 3;
    private static final double FLASH = 0.13;
    private static final double AFTERGLOW = 0.9;

    private long last;
    private boolean started;
    private double speed;
    private double angle;
    private double time;
    /** 摊开的是第几个两页；翻页时 from → to，flip 从 0 走到 1。 */
    private int from;
    private int to;
    private double flip = 1;
    private double gearSpeed;
    private double gear;
    private float lamp;
    private float lampHot;
    private boolean wasFinished;
    private boolean flashing;
    private long finishAt;

    /**
     * @param now     单调时钟（纳秒）
     * @param playing 正在出声（暂停、停止、游戏暂停时 false）
     * @param measure 放到第几小节（从 0 起）；没在播放时 −1（停在原来那一页）
     * @param beat    这一小节里走到第几拍（{@link StageNotes#beat}）；不知道时 −1
     * @param beatsPerSecond 此刻每秒几拍（{@link StageNotes#beatsPerSecond}）；不知道时 0
     * @param finished 刚自然播完、正在向右侧输出红石信号（方块状态 powering）
     */
    public void update(long now, boolean playing, int measure, double beat, double beatsPerSecond, boolean finished) {
        double dt = started ? Math.max(0, Math.min(0.1, (now - last) / 1e9)) : 0;
        started = true;
        last = now;
        speed += ((playing ? 1 : 0) - speed) * Math.min(1, dt * 2.5);
        angle = (angle + dt * TURN_SPEED * speed) % (2 * Math.PI);
        time += dt;
        if (flip < 1) {
            flip = Math.min(1, flip + dt / FLIP_SECONDS);
        }
        int want = measure < 0 ? to : measure / MEASURES_PER_SPREAD;
        if (flip >= 1 && want != to) {
            from = to;
            to = want;
            flip = 0;
        }
        // 齿轮：转速跟着曲子的速度，每拍一冲；停下时滑行着停住
        double turn = playing ? (beatsPerSecond > 0 ? beatsPerSecond : LEAD_IN_BEATS) * TOOTH : 0;
        gearSpeed += (turn - gearSpeed) * Math.min(1, dt * 2.5);
        double surge = playing && beat >= 0 ? 1 + SURGE * Math.cos(2 * Math.PI * beat) : 1;
        gear = (gear + dt * gearSpeed * surge) % (2 * Math.PI);
        // 灯：播放时每拍亮一下（重拍更亮、亮得更久、发白），两拍之间留一点底光
        float level = playing ? LAMP_REST : 0;
        float hot = 0;
        if (playing && beat >= 0) {
            boolean down = beat < 1;
            double k = Math.max(0, 1 - (beat - Math.floor(beat)) / (down ? 0.7 : 0.45));
            level += (float) ((1 - LAMP_REST) * (down ? 1 : 0.8) * k * k);
            hot = down ? (float) (k * k) : 0;
        }
        // 播完：快闪几下，最后一下慢慢暗掉
        if (finished && !wasFinished) {
            finishAt = now;
            flashing = true;
        }
        wasFinished = finished;
        if (flashing) {
            double t = (now - finishAt) / 1e9;
            double fade = (2 * FLASHES - 1) * FLASH;
            double k = t < fade ? 1 - (int) (t / FLASH) % 2 : 1 - (t - fade) / AFTERGLOW;
            flashing = k > 0 || t < fade;
            float f = k <= 0 ? 0 : (float) (k * k);
            if (f >= level) {
                level = f;
                hot = f;
            }
        }
        lamp = level;
        lampHot = hot;
    }

    public double angle() {
        return angle;
    }

    /** 从第一次画起过了多久（秒）：上下浮动用。 */
    public double time() {
        return time;
    }

    /** 齿轮转过的角度（弧度）。 */
    double gear() {
        return gear;
    }

    /** 灯多亮：0 = 灭着，1 = 最亮。 */
    float lamp() {
        return lamp;
    }

    /** 灯发白的程度 0..1（重拍、播完的闪烁）。 */
    float lampHot() {
        return lampHot;
    }

    boolean flipping() {
        return flip < 1;
    }

    /** 翻过去的角度：0 = 平躺在右边，π = 平躺在左边。往回翻时反过来走。 */
    double flipAngle() {
        double e = flip * flip * (3 - 2 * flip);
        return Math.PI * (to >= from ? e : 1 - e);
    }

    /** 翻页时在前面（页码小）的两页；没在翻时是当前的两页。 */
    int lowSpread() {
        return flipping() ? Math.min(from, to) : to;
    }

    /** 翻页时在后面（页码大）的两页；没在翻时是当前的两页。 */
    int highSpread() {
        return flipping() ? Math.max(from, to) : to;
    }
}
