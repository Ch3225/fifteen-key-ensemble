package io.github.ch3225.fifteenkey.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 十五个按钮上的动画：按下时往外扩的波纹；曲子演奏到这个音时边缘亮起；弹对时十二点那条线亮起来并冒粒子；
 * 按下、松开时底色的过渡；一首曲子弹完、成绩够了时所有按钮一起亮（{@link #finale}）。
 * 别的声部和别的玩家弹到时的小图形见 {@link Neighbors}。
 *
 * <p>长度都以按钮边长为单位，所以窗口大小变了也不受影响。波纹要撞到别的按钮，用的是整块键盘的坐标：
 * 第 0 个按钮的中心是原点，相邻按钮相距 pitch。</p>
 *
 * <p><b>波纹</b>由一圈往外走的点连成。某个方向此刻走多快，只由（按钮、方向、走了多远、当前时刻）决定，而且永远大于 0，
 * 所以同一个按钮连着按，后一圈在撞到东西之前追不上前一圈。走得越远，各方向的快慢差得越多：
 * 刚出来时是整齐的按钮形状，越往外越不规则。碰到按钮（包括自己）就像光一样反射。</p>
 */
final class KeyEffects {
    private static final int COLS = 5;
    private static final int RAYS = 240;
    private static final double RIPPLE_LIFE = 1.5;
    /** 每反射一次剩下多少亮度。 */
    private static final double BOUNCE_LOSS = 0.85;
    /** 波纹断口处，每隔一个点亮度最多升多少。 */
    private static final double BREAK_FADE = 0.14;
    private static final int MAX_PARTICLES = 900;
    private static final double MAX_DT = 0.05;
    private static final double STEP = 0.006;

    private static final double[] SIN = new double[RAYS];
    private static final double[] COS = new double[RAYS];

    static {
        for (int i = 0; i < RAYS; i++) {
            double a = i * 2 * Math.PI / RAYS;
            SIN[i] = Math.sin(a);
            COS[i] = Math.cos(a);
        }
    }

    /** 一圈波纹：第 i 个点的位置、方向、走了多远、亮度；path 记着先后撞过哪些按钮，撞得不一样的相邻两点之间断开。 */
    private static final class Ripple {
        final int key;
        final double[] x = new double[RAYS];
        final double[] y = new double[RAYS];
        final double[] dx = SIN.clone();
        final double[] dy = new double[RAYS];
        final double[] gone = new double[RAYS];
        final double[] power = new double[RAYS];
        final int[] path = new int[RAYS];
        double age;

        Ripple(int key, double pitch, double corner) {
            this.key = key;
            for (int i = 0; i < RAYS; i++) {
                double r = Mesh.rim(0.5, corner, SIN[i], COS[i]) + 0.01;
                x[i] = key % COLS * pitch + r * SIN[i];
                y[i] = key / COLS * pitch - r * COS[i];
                dy[i] = -COS[i];
                power[i] = 1;
            }
        }
    }

    private static final class Particle {
        int key;
        int color;
        double x, y, vx, vy, age, life, radius;
        /** 往下掉得多快、横向停得多快：弹中的火花是溅出去再落下，曲终的光点是慢慢往上飘。 */
        double gravity = 7.5, drag = 1.6;
    }

    /** 弹中的火花最后变成的金色。 */
    static final int GOLD = 0xFFC93C;
    /** 火花刚冒出来时带几成金色（“微微发金黄”）。 */
    private static final double GOLD_AT_BIRTH = 0.28;
    /** 过了寿命的这么多以后已经全是金色（最后一段在淡出，留给它看得见的时间）。 */
    private static final double GOLD_BY = 0.7;

    /**
     * 弹中时冒的火花的颜色（决策 #63）：刚冒出来是原来的颜色带一点金黄，往下落的过程中越来越金，快消失时是金色。
     *
     * @param base 原来的颜色（白或这个键的颜色）
     * @param life 已经过了寿命的几成（0..1）
     */
    static int sparkColor(int base, double life) {
        double t = Math.max(0, Math.min(1, life / GOLD_BY));
        return KeyboardTheme.mix(base, GOLD, GOLD_AT_BIRTH + (1 - GOLD_AT_BIRTH) * t) & 0xFFFFFF;
    }

    private final Random random = new Random();
    private final int rows;
    private final double[] flare;
    private final double[] glow;
    private final double[] press;
    private final List<Ripple> ripples = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private double pitch = 1.3;
    private double corner = 0.22;
    /** 曲终特效放到哪一档（0 = 没有）、放到了音效的第几秒、音效放得多快。 */
    private int finale;
    private double finaleAge;
    private double finaleRate = 1;
    /** 波纹快慢变化用的时钟（秒）。 */
    private double clock;

    KeyEffects(int keys) {
        rows = keys / COLS;
        flare = new double[keys];
        glow = new double[keys];
        press = new double[keys];
    }

    /** @param pitch 相邻按钮的中心相距几个按钮边长；corner 圆角半径是边长的几分之几 */
    void layout(double pitch, double corner) {
        this.pitch = pitch;
        this.corner = corner;
        ripples.clear();
    }

    void ripple(int key) {
        ripples.add(new Ripple(key, pitch, corner));
    }

    /** 弹对了：十二点的线亮起来，冒一蓬粒子。 */
    void burst(int key) {
        flare[key] = 1;
        emit(key, 30);
    }

    /** 长音按着：线一直亮着，不断冒小火花。每帧调用。 */
    void sustain(int key, double dt) {
        flare[key] = Math.max(flare[key], 0.55);
        if (random.nextDouble() < dt * 38) {
            emit(key, 1);
        }
    }

    /** 曲子正在演奏这个音，已经响了 seconds 秒：边缘先猛地一亮，再留一点光直到音结束。每帧调用。 */
    void sounding(int key, double seconds) {
        glow[key] = Math.max(glow[key], 0.35 + 0.65 * Math.exp(-5 * seconds));
    }

    /** 按着（down）或松开。每帧调用。 */
    void press(int key, boolean down, double dt) {
        press[key] += ((down ? 1 : 0) - press[key]) * (1 - Math.exp(-dt * (down ? 45 : 14)));
    }

    double glow(int key) {
        return glow[key];
    }

    double press(int key) {
        return press[key];
    }

    private void emit(int key, int count) {
        for (int i = 0; i < count && particles.size() < MAX_PARTICLES; i++) {
            Particle p = new Particle();
            boolean big = random.nextDouble() < 0.25;
            double up = random.nextDouble();
            p.key = key;
            p.color = random.nextDouble() < 0.35 ? 0xFFFFFF : KeyboardTheme.NOTE_ARGB[key % 7] & 0xFFFFFF;
            p.x = (random.nextDouble() - 0.5) * 0.04;
            p.y = -0.5 + random.nextDouble() * 0.46; // 从十二点那条线上冒出来
            p.vx = (random.nextDouble() - 0.5) * (2.2 + up * 2);
            p.vy = -(0.8 + up * 2.6);
            p.life = 0.35 + random.nextDouble() * 0.5;
            p.radius = big ? 0.045 : 0.022;
            particles.add(p);
        }
    }

    // =========================================================== 每帧

    void tick(double seconds) {
        double dt = Math.max(0, Math.min(MAX_DT, seconds));
        for (int i = 0; i < flare.length; i++) {
            flare[i] *= Math.exp(-dt * 7);
            glow[i] *= Math.exp(-dt * 9);
        }
        int steps = Math.max(1, (int) Math.ceil(dt / STEP));
        double h = dt / steps;
        ripples.removeIf(r -> (r.age += dt) >= RIPPLE_LIFE);
        for (int s = 0; s < steps; s++) {
            for (Ripple r : ripples) {
                for (int i = 0; i < RAYS; i++) {
                    advance(r, i, h);
                }
            }
            clock += h;
        }
        if (finale > 0) {
            if (finale == FINALE_TIERS && finaleAge < FINALE_SPARKLE) {
                for (int i = 0; i < flare.length; i++) { // 平常稀稀落落，铃响的那一下多一些
                    double often = 1.1 + 7 * bells(finaleAge - finaleDelay(i));
                    if (finaleLight(i) > 0.3 && random.nextDouble() < dt * often) {
                        sparkle(i);
                    }
                }
            }
            finaleAge += dt * finaleRate;
            if (finaleAge >= FINALE_SECONDS[finale]) {
                finale = 0;
            }
        }
        particles.removeIf(p -> (p.age += dt) >= p.life);
        for (Particle p : particles) {
            p.vy += p.gravity * dt;
            p.vx *= 1 - p.drag * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
        }
    }

    // =========================================================== 曲终（决策 #71）

    /** 一共三档：1 = 中了八成，2 = 九成五（银），3 = 全中（金）。 */
    static final int FINALE_TIERS = 3;
    /** 九成五那一档的银色。和按钮自己的颜色混着用，不是纯银。 */
    static final int SILVER = 0xE4EAF4;
    /** 银、金各盖住按钮自己颜色的几成。 */
    private static final double SILVER_MIX = 0.72;
    private static final double GOLD_MIX = 0.86;
    /**
     * 三档各放多久；下标 = 档次。和音效听得见的那一段一样长（三档的音效是同一个慢慢亮起来的长音：八成只有长音，
     * 九成五中间加一声很轻的铃，全中加三声）。这里的秒都是音效原速时的秒：音效要移到谱子的调上，
     * 放得快一些或慢一些，光跟着一起快慢（{@link #finale(int, double)}）。
     */
    private static final double[] FINALE_SECONDS = {0, 4.2, 4.3, 5.2};
    /** 最后用多久慢慢暗下去。 */
    private static final double[] FINALE_FADE = {0, 2.0, 1.9, 1.8};
    /** 音效里的铃响在第几秒。铃响的时候，光从中间往外再亮一下。 */
    private static final double[][] FINALE_BELLS = {{}, {}, {1.30}, {0.80, 1.80, 2.80}};
    /** 八成没有铃：中途光自己再荡一圈的时刻。 */
    private static final double FINALE_SECOND_WAVE = 1.5;
    /** 平常的亮度；铃响（和刚亮起来）的那一下到 1。 */
    private static final double FINALE_LEVEL = 0.68;
    /** 从正中间的按钮往外一圈一圈亮起来：隔一个按钮晚这么久。 */
    private static final double FINALE_SPREAD = 0.10;
    /** 全中时，到这一秒为止有金色的光点从按钮上慢慢飘起来。 */
    private static final double FINALE_SPARKLE = 4.0;

    /** 同 {@link #finale(int, double)}，音效按原速放。 */
    void finale(int tier) {
        finale(tier, 1);
    }

    /**
     * 一首曲子弹完、成绩够了：所有按钮的边缘一起发光，和这一档的音效一样长。
     *
     * @param tier 1 = 中了八成：各自的颜色，从中间向外荡开一圈，留一层余光，中途再荡一圈；2 = 九成五：带银色的光，
     *             有一道亮光沿着边缘转；3 = 全中：金色的光，更亮、更久，两道亮光，还有金色的光点飘起来；别的数 = 停掉
     * @param rate 音效放得多快（1 = 原速）
     */
    void finale(int tier, double rate) {
        finale = tier >= 1 && tier <= FINALE_TIERS ? tier : 0;
        finaleAge = 0;
        finaleRate = rate > 0 ? rate : 1;
    }

    /** 现在放的是哪一档；0 = 没有在放。 */
    int finaleTier() {
        return finale;
    }

    /** 还在飞的粒子（弹中的火花、曲终的光点）有几个。 */
    int sparks() {
        return particles.size();
    }

    /** 这一档放多久（音效原速时的秒）。 */
    static double finaleSeconds(int tier) {
        return FINALE_SECONDS[tier];
    }

    /** 这一档的光是什么颜色（按钮自己的颜色 rgb 掺进银或金）。 */
    static int finaleColor(int tier, int rgb) {
        return tier == 2 ? KeyboardTheme.mix(rgb, SILVER, SILVER_MIX) : tier == 3 ? KeyboardTheme.mix(rgb, GOLD, GOLD_MIX) : rgb & 0xFFFFFF;
    }

    /** 这个按钮比正中间的晚多久亮。 */
    private double finaleDelay(int key) {
        return FINALE_SPREAD * Math.hypot(key % COLS - (COLS - 1) / 2.0, key / COLS - (rows - 1) / 2.0);
    }

    /** 一下亮起、慢慢暗下去：x = 离那一下过了多久（之前是负的）。 */
    private static double pulse(double x) {
        return x < 0 ? Math.exp(-(x / 0.06) * (x / 0.06)) : Math.exp(-x / 0.5);
    }

    /** 这一档的铃在 t 时刻让光多亮了几成（0..1）。 */
    private double bells(double t) {
        double most = 0;
        for (double bell : FINALE_BELLS[finale]) {
            most = Math.max(most, pulse(t - bell));
        }
        return most;
    }

    /** 第 key 个按钮此刻的光有多亮（0..1）。 */
    double finaleLight(int key) {
        if (finale == 0) {
            return 0;
        }
        double t = finaleAge - finaleDelay(key);
        // 最远的按钮也要在这一档结束前暗下去
        double left = FINALE_SECONDS[finale] - FINALE_SPREAD * Math.hypot((COLS - 1) / 2.0, (rows - 1) / 2.0) - t;
        if (t <= 0 || left <= 0) {
            return 0;
        }
        double out = smooth(left / FINALE_FADE[finale]);
        if (finale == 1) { // 亮一下，留一层余光，中途再荡一圈
            double flash = smooth(t / 0.12) * Math.exp(-Math.max(0, t - 0.12) / 0.45);
            double glow = smooth(t / 0.5) * (0.5 + 0.35 * pulse(t - FINALE_SECOND_WAVE));
            return Math.max(flash, glow) * out;
        }
        double lift = Math.max(bells(t), Math.exp(-Math.max(0, t - 0.3) / 0.5)); // 刚亮起来的那一下也是满的
        return smooth(t / 0.3) * out * (FINALE_LEVEL + (1 - FINALE_LEVEL) * lift);
    }

    /** 全中时飘起来的一个光点：从按钮的上半圈边缘出发，慢慢往上，不往下掉。 */
    private void sparkle(int key) {
        if (particles.size() >= MAX_PARTICLES) {
            return;
        }
        Particle p = new Particle();
        double a = (random.nextDouble() - 0.5) * Math.PI; // 十二点两侧各 90°
        double r = Mesh.rim(0.5, corner, Math.sin(a), Math.cos(a));
        p.key = key;
        p.color = random.nextDouble() < 0.3 ? 0xFFFFFF : 0xFFE9A8;
        p.x = r * Math.sin(a);
        p.y = -r * Math.cos(a);
        p.vx = (random.nextDouble() - 0.5) * 0.25;
        p.vy = -(0.18 + random.nextDouble() * 0.42);
        p.gravity = -0.12;
        p.drag = 0.4;
        p.life = 0.9 + random.nextDouble() * 0.9;
        p.radius = random.nextDouble() < 0.3 ? 0.034 : 0.02;
        particles.add(p);
    }

    /** 画在按钮上面、文字下面的：曲终时边缘的光。 */
    void renderFinale(KeyboardCanvas c, Mesh m, Place place, double half, double corner, double[] angles) {
        if (finale == 0) {
            return;
        }
        double px = c.pixel();
        double size = half * 2;
        for (int k = 0; k < flare.length; k++) {
            double e = finaleLight(k);
            if (e < 0.004) {
                continue;
            }
            int rgb = finaleColor(finale, KeyboardTheme.NOTE_ARGB[k % 7] & 0xFFFFFF);
            double cx = place.x(k);
            double cy = place.y(k);
            double spread = size * (finale == 3 ? 0.36 : finale == 2 ? 0.27 : 0.20);
            m.halo(cx, cy, half, corner, spread, angles, KeyboardTheme.withAlpha(rgb, (float) (0.85 * e)));
            if (finale > 1) { // 按钮面上也映着一点光
                m.roundRect(cx, cy, half, corner, angles, KeyboardTheme.withAlpha(rgb, (float) (0.13 * e)));
            }
            double w = Math.max(px * 1.5, size * (0.04 + 0.03 * e));
            int edge = KeyboardTheme.mix(rgb, 0xFFFFFF, finale == 1 ? 0.45 * e : 0.3);
            m.ring(cx, cy, half, corner, w, angles, KeyboardTheme.withAlpha(edge, (float) e), px);
            if (finale > 1) { // 沿着边缘转的亮光：银一道、转一圈半；金两道
                double t = finaleAge - finaleDelay(k);
                int glints = finale == 3 ? 2 : 1;
                for (int g = 0; g < glints; g++) {
                    double at = 315 + 360 * t / (finale == 3 ? 1.7 : 1.5) + g * 180;
                    glint(m, cx, cy, half, corner, angles, at, finale == 3 ? 30 : 24, w, size * 0.06,
                            KeyboardTheme.mix(rgb, 0xFFFFFF, 0.8), 0.95 * e);
                }
            }
        }
        m.flush(c, false);
    }

    /** 边缘上 at 度附近的一段亮光：正中最亮，沿着边往两头、往里外都淡出去。 */
    private static void glint(Mesh m, double cx, double cy, double half, double corner, double[] angles,
                              double at, double sigma, double w, double soft, int rgb, double strength) {
        double[] insets = {-soft, w / 2, w + soft};
        for (int i = 1; i < angles.length; i++) {
            int a = KeyboardTheme.withAlpha(rgb, (float) (strength * bell(angles[i - 1] - at, sigma)));
            int b = KeyboardTheme.withAlpha(rgb, (float) (strength * bell(angles[i] - at, sigma)));
            if ((a >>> 24) == 0 && (b >>> 24) == 0) {
                continue;
            }
            for (int band = 0; band < 2; band++) {
                double h1 = half - insets[band];
                double h2 = half - insets[band + 1];
                double[] p1 = Mesh.point(cx, cy, h1, corner - insets[band], angles[i - 1]);
                double[] q1 = Mesh.point(cx, cy, h1, corner - insets[band], angles[i]);
                double[] p2 = Mesh.point(cx, cy, h2, corner - insets[band + 1], angles[i - 1]);
                double[] q2 = Mesh.point(cx, cy, h2, corner - insets[band + 1], angles[i]);
                int ca = band == 0 ? a & 0xFFFFFF : a;
                int cb = band == 0 ? b & 0xFFFFFF : b;
                int da = band == 0 ? a : a & 0xFFFFFF;
                int db = band == 0 ? b : b & 0xFFFFFF;
                m.quad(p1[0], p1[1], ca, q1[0], q1[1], cb, q2[0], q2[1], db, p2[0], p2[1], da);
            }
        }
    }

    /** 离正中 degrees 度（绕圈算最近的那一边）处有多亮。 */
    private static double bell(double degrees, double sigma) {
        double d = Math.abs(degrees % 360);
        d = Math.min(d, 360 - d) / sigma;
        return Math.exp(-d * d);
    }

    /** 各方向快慢的变化，平均为 0，范围在 ±1 之内。 */
    private static double flow(int key, double angle, double t) {
        return (0.42 * Math.sin(2 * angle + 1.3 * t + key * 1.7)
                + 0.34 * Math.sin(3 * angle - 2.1 * t + key * 2.9)
                + 0.26 * Math.sin(5 * angle + 2.9 * t + key * 0.8)
                + 0.18 * Math.sin(8 * angle - 4.3 * t + key * 4.1)) / 1.2;
    }

    private void advance(Ripple r, int i, double h) {
        double far = r.gone[i];
        double uneven = 0.85 * smooth(far / 0.7);
        double v = (0.62 + 1.5 * Math.exp(-2.2 * far)) * (1 + uneven * flow(r.key, i * 2 * Math.PI / RAYS, clock));
        double x = r.x[i] + r.dx[i] * v * h;
        double y = r.y[i] + r.dy[i] * v * h;
        r.gone[i] = far + v * h;

        // 离得最近的按钮
        int col = (int) Math.max(0, Math.min(COLS - 1, Math.round(x / pitch)));
        int row = (int) Math.max(0, Math.min(rows - 1, Math.round(y / pitch)));
        double cx = x - col * pitch;
        double cy = y - row * pitch;
        double inner = 0.5 - corner;
        double qx = Math.abs(cx) - inner;
        double qy = Math.abs(cy) - inner;
        double ox = Math.max(qx, 0);
        double oy = Math.max(qy, 0);
        double depth = Math.hypot(ox, oy) + Math.min(Math.max(qx, qy), 0) - corner; // 到圆角方块边缘的距离，里面是负的
        if (depth < 0) {
            double nx;
            double ny;
            if (ox > 0 && oy > 0) {
                double len = Math.hypot(ox, oy);
                nx = ox / len;
                ny = oy / len;
            } else {
                nx = qx > qy ? 1 : 0;
                ny = 1 - nx;
            }
            nx *= Math.signum(cx);
            ny *= Math.signum(cy);
            x -= nx * depth;
            y -= ny * depth;
            double into = r.dx[i] * nx + r.dy[i] * ny;
            if (into < 0) {
                r.dx[i] -= 2 * into * nx;
                r.dy[i] -= 2 * into * ny;
                r.power[i] *= BOUNCE_LOSS;
                r.path[i] = r.path[i] * 31 + row * COLS + col + 1;
            }
        }
        r.x[i] = x;
        r.y[i] = y;
    }

    private static double smooth(double t) {
        double c = Math.max(0, Math.min(1, t));
        return c * c * (3 - 2 * c);
    }

    // =========================================================== 画

    /** 按钮中心的位置。 */
    interface Place {
        double x(int key);

        double y(int key);
    }

    /** 画在按钮下面的：波纹。刚出来时细而清楚，越往外越粗、越淡。 */
    void renderRipples(KeyboardCanvas c, Mesh m, Place place, double size) {
        double px = c.pixel();
        double x0 = place.x(0);
        double y0 = place.y(0);
        double[] ax = new double[RAYS];
        double[] ay = new double[RAYS];
        double[] light = new double[RAYS];
        for (Ripple r : ripples) {
            double life = r.age / RIPPLE_LIFE;
            double w = (0.02 + 0.2 * smooth(life * 1.15)) * size;
            double soft = Math.max(px, w * (0.25 + 0.75 * smooth(life * 2)));
            for (int i = 0; i < RAYS; i++) {
                ax[i] = x0 + r.x[i] * size;
                ay[i] = y0 + r.y[i] * size;
                light[i] = Math.min(joint(r, i, (i + 1) % RAYS), joint(r, (i + RAYS - 1) % RAYS, i));
            }
            for (int i = 1; i < RAYS * 2; i++) { // 断口处用几个点的长度慢慢淡出，两个方向各走一遍
                int k = RAYS * 2 - 1 - i;
                light[i % RAYS] = Math.min(light[i % RAYS], light[(i - 1) % RAYS] + BREAK_FADE);
                light[k % RAYS] = Math.min(light[k % RAYS], light[(k + 1) % RAYS] + BREAK_FADE);
            }
            int rgb = KeyboardTheme.mix(KeyboardTheme.NOTE_ARGB[r.key % 7], 0xFFFFFF, 0.45 - 0.2 * life);
            double strength = Math.pow(1 - life, 1.3) * (1 - 0.5 * smooth(life * 2));
            ribbon(m, r, ax, ay, light, w, soft, rgb, strength);
        }
        m.flush(c, false);
    }

    /** 相邻两点之间的线有多亮：撞过的按钮不同就断开；被拉得越长越淡。 */
    private static double joint(Ripple r, int i, int k) {
        if (r.path[i] != r.path[k]) {
            return 0;
        }
        double gap = Math.hypot(r.x[i] - r.x[k], r.y[i] - r.y[k]);
        double usual = 0.035 * (1 + r.gone[i]);
        return Math.min(r.power[i], r.power[k]) * Math.min(1, usual / Math.max(gap, 1e-6));
    }

    /** 沿着点连成的带子，两边羽化。 */
    private static void ribbon(Mesh m, Ripple r, double[] ax, double[] ay, double[] light, double w, double soft, int rgb, double strength) {
        double in = Math.max(0, (w - soft) / 2);
        double[] offsets = {-in - soft, -in, in, in + soft};
        double[] p = new double[8];
        double[] q = new double[8];
        for (int i = 0; i < RAYS; i++) {
            int k = (i + 1) % RAYS;
            if (r.path[i] != r.path[k]) {
                continue;
            }
            int a = KeyboardTheme.withAlpha(rgb, (float) (strength * light[i]));
            int b = KeyboardTheme.withAlpha(rgb, (float) (strength * light[k]));
            if ((a >>> 24) == 0 && (b >>> 24) == 0) {
                continue;
            }
            edge(r, ax, ay, i, offsets, p);
            edge(r, ax, ay, k, offsets, q);
            int[] ca = {rgb, a, a, rgb};
            int[] cb = {rgb, b, b, rgb};
            for (int j = 0; j < 3; j++) {
                m.quad(p[j * 2], p[j * 2 + 1], ca[j], q[j * 2], q[j * 2 + 1], cb[j],
                        q[j * 2 + 2], q[j * 2 + 3], cb[j + 1], p[j * 2 + 2], p[j * 2 + 3], ca[j + 1]);
            }
        }
    }

    /** 第 i 个点沿法线方向的四个顶点。法线用连着的前后两点算。 */
    private static void edge(Ripple r, double[] ax, double[] ay, int i, double[] offsets, double[] out) {
        int prev = (i + RAYS - 1) % RAYS;
        int next = (i + 1) % RAYS;
        int a = r.path[prev] == r.path[i] ? prev : i;
        int b = r.path[next] == r.path[i] ? next : i;
        double tx = ax[b] - ax[a];
        double ty = ay[b] - ay[a];
        double len = Math.max(1e-9, Math.hypot(tx, ty));
        for (int j = 0; j < 4; j++) {
            out[j * 2] = ax[i] + ty / len * offsets[j];
            out[j * 2 + 1] = ay[i] - tx / len * offsets[j];
        }
    }

    /** 画在最上面的：弹对时的亮线和粒子。 */
    void renderHits(KeyboardCanvas c, Mesh m, Place place, double size) {
        double px = c.pixel();
        for (int k = 0; k < flare.length; k++) {
            double f = flare[k];
            if (f < 0.01) {
                continue;
            }
            double x = place.x(k);
            double top = place.y(k) - size * (0.5 + 0.05 * f);
            double bottom = place.y(k) - size * 0.06;
            int rgb = KeyboardTheme.NOTE_ARGB[k % 7];
            double w = size * (0.6 + 0.4 * f);
            m.line(x, bottom, x, top, w * 0.05, KeyboardTheme.withAlpha(rgb, (float) (0.40 * f)), KeyboardTheme.withAlpha(rgb, (float) (0.40 * f)), w * 0.30);
            m.line(x, bottom, x, top, w * 0.06, KeyboardTheme.withAlpha(rgb, (float) (0.85 * f)), KeyboardTheme.withAlpha(rgb, (float) (0.85 * f)), w * 0.06);
            m.line(x, bottom, x, top, Math.max(px * 1.5, w * 0.035), KeyboardTheme.withAlpha(0xFFFFFF, (float) f), KeyboardTheme.withAlpha(0xFFFFFF, (float) f), px);
        }
        for (Particle p : particles) {
            double a = 1 - p.age / p.life;
            double x = place.x(p.key) + p.x * size;
            double y = place.y(p.key) + p.y * size;
            double g = p.radius * size * 3;
            int gold = sparkColor(p.color, p.age / p.life);
            int glowColor = KeyboardTheme.withAlpha(gold, (float) (0.30 * a));
            int edge = gold;
            for (int i = 0; i < 8; i++) { // 柔光圆
                int j = i * RAYS / 8;
                int k = (i + 1) * RAYS / 8 % RAYS;
                m.tri(x, y, glowColor, x + g * SIN[j], y + g * COS[j], edge, x + g * SIN[k], y + g * COS[k], edge);
            }
        }
        m.flush(c, true);
        for (Particle p : particles) {
            double a = 1 - p.age / p.life;
            double x = place.x(p.key) + p.x * size;
            double y = place.y(p.key) + p.y * size;
            int gold = sparkColor(p.color, p.age / p.life);
            int color = KeyboardTheme.withAlpha(gold, (float) (0.95 * a));
            double w = Math.max(px * 1.5, p.radius * size * 2 * (0.4 + 0.6 * a));
            // 沿速度方向拉长一点，像火花
            m.line(x + p.vx * size * 0.006, y + p.vy * size * 0.006, x - p.vx * size * 0.022, y - p.vy * size * 0.022, w,
                    color, KeyboardTheme.withAlpha(gold, (float) (0.45 * a)), px);
        }
        m.flush(c, false);
    }
}
