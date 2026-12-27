package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.State;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;

import java.util.List;
import java.util.function.IntPredicate;

/**
 * 跟弹的两种提示：琴键条上方的瀑布流、十五个按钮里的扇形。两者用同一个时间尺度：一小节。
 *
 * <p>扇形：指针从十二点出发顺时针转，一圈 = 一小节，转回十二点的那一刻就是按下的时候；指针后面的扇形有多大就按多久，
 * 过了十二点的部分消失，收完就松手。颜色是一层<b>固定不动</b>的渐变（十二点刚过全透明，顺时针到十二点前不透明），
 * 扇形只是遮罩，决定哪里露出来。</p>
 */
final class FollowPainter {
    private FollowPainter() {
    }

    // =========================================================== 按钮

    /** 平时的底色：很透的白；按下时盖上一层半透的黑，连同扇形一起暗下去、发灰。 */
    private static final double IDLE_WHITE = 0.17;
    private static final double PRESS_BLACK = 0.46;
    /** 乐器发不出的音：按钮和提示只剩这么明显。 */
    private static final double UNPLAYABLE = 0.35;

    /**
     * 一个按钮：底色、扇形、每拍的小刻度、指针、按下时的暗层、描边。文字由调用方画在上面。
     *
     * @param slots 谱子里的音归第几个按钮弹
     * @param slot  这是第几个按钮
     * @param playable 现在发得出声；发不出时整个按钮连同提示都很暗
     * @param rgb   按钮的颜色
     * @param show  提示有多明显 0..1：不播放时是 0，只剩底色和描边
     * @param press 按下的程度 0..1（按下、松开有过渡）
     * @param glow  边缘有多亮 0..1：曲子演奏到这个音时亮起
     */
    static void button(Mesh m, FollowSession s, Slots slots, int slot, boolean playable, double cx, double cy, double half, double corner,
                       double[] angles, int rgb, double show, double press, double glow, double px) {
        double size = half * 2;
        double dim = playable ? 1 : UNPLAYABLE;
        show *= dim;
        m.roundRect(cx, cy, half, corner, angles, KeyboardTheme.withAlpha(0xFFFFFF, (float) (IDLE_WHITE * dim)));
        FollowTrack track = s.track();
        if (show > 0.01 && track != null && s.part() >= 0) {
            List<FollowTrack.Note> notes = track.notes();
            for (int layer = 0; layer < 2; layer++) { // 先铺所有扇形，再画所有指针
                for (FollowSession.View v : s.views()) {
                    for (int i = visibleFrom(track, v.tick()); i < notes.size(); i++) {
                        FollowTrack.Note n = notes.get(i);
                        double turn = 1 - (n.startTick() - v.tick()) / n.barTicks();
                        if (turn <= 0) {
                            if (n.startTick() - v.tick() > maxBar(track, v.tick())) {
                                break;
                            }
                            continue;
                        }
                        if (n.part() != s.part() || n.offTick() <= v.tick() || slots.slotOf(n) != slot) {
                            continue;
                        }
                        boolean missed = s.state(v.pass(), n) == State.MISSED;
                        double head = 360 * turn;
                        if (layer == 0) {
                            double tail = 360 * (1 - (n.offTick() - v.tick()) / n.barTicks());
                            fan(m, cx, cy, half, corner, angles, Math.max(0, tail), Math.min(360, head), rgb, (missed ? 0.3 : 1) * show);
                        } else if (head <= 360) {
                            double[] p = Mesh.point(cx, cy, half, corner, head);
                            int white = KeyboardTheme.withAlpha(0xFFFFFF, (float) ((0.12 + 0.88 * head / 360) * (missed ? 0.35 : 1) * show));
                            m.line(cx, cy, p[0], p[1], Math.max(px * 1.6, size * 0.036), white, white, px);
                        }
                    }
                }
            }
            int beats = track.beatsAt(s.views().get(0).tick());
            for (int i = 0; i < beats; i++) {
                double deg = i * 360.0 / beats;
                double[] out = Mesh.point(cx, cy, half, corner, deg);
                double t = 0.12;
                int white = KeyboardTheme.withAlpha(0xFFFFFF, (float) ((i == 0 ? 0.75 : 0.34) * show));
                m.line(out[0], out[1], out[0] + (cx - out[0]) * t, out[1] + (cy - out[1]) * t, Math.max(px, size * 0.02), white, white, px);
            }
        }
        if (press > 0.01) {
            m.roundRect(cx, cy, half, corner, angles, KeyboardTheme.withAlpha(0x000000, (float) (PRESS_BLACK * press)));
        }
        if (glow > 0.01) { // 外面一圈柔光
            m.halo(cx, cy, half, corner, size * 0.16, angles, KeyboardTheme.withAlpha(rgb, (float) (0.75 * glow * dim)));
        }
        m.ring(cx, cy, half, corner, Math.max(px * 1.5, size * (0.034 + 0.026 * glow)), angles,
                KeyboardTheme.withAlpha(KeyboardTheme.mix(rgb, 0xFFFFFF, glow), (float) dim), px);
    }

    /** 固定渐变里露出 [lo, hi] 度的那一块。每个角度的透明度只由角度决定。 */
    private static void fan(Mesh m, double cx, double cy, double half, double corner, double[] angles,
                            double lo, double hi, int rgb, double strength) {
        double a = lo;
        double[] p = Mesh.point(cx, cy, half, corner, a);
        for (double stop : angles) {
            if (stop <= a) {
                continue;
            }
            double b = Math.min(stop, hi);
            double[] q = Mesh.point(cx, cy, half, corner, b);
            m.tri(cx, cy, KeyboardTheme.withAlpha(rgb, (float) ((a + b) / 720 * strength)),
                    p[0], p[1], KeyboardTheme.withAlpha(rgb, (float) (a / 360 * strength)),
                    q[0], q[1], KeyboardTheme.withAlpha(rgb, (float) (b / 360 * strength)));
            a = b;
            p = q;
            if (a >= hi) {
                break;
            }
        }
    }

    /** 一小节最长算到这么长：之后的音还没进入画面，可以不看了（中途变拍号时各音的小节长度可能不同）。 */
    private static double maxBar(FollowTrack track, double tick) {
        return track.barTicksAt(tick) * 4.0;
    }

    /** 从哪个音开始看：早就结束的音可以跳过。很长的音可能在很久以前就开始了，所以往前多看几小节。 */
    private static int visibleFrom(FollowTrack track, double tick) {
        return track.firstFrom(track.score().tempo().secondsAt(tick - track.barTicksAt(tick) * 8.0));
    }

    // =========================================================== 瀑布流

    /**
     * 瀑布流里两种“不是按钮颜色”的音，一定要一眼分得开（决策 #67）：
     * 别的乐器的音是很透的灰色，只留个影子；跟弹的这个声部里十五键弹不到的音（半音、超出范围）是白色，接近不透明。
     */
    static final int OTHER_PART_RGB = 0x8E97A4;
    static final double OTHER_PART = 0.10;
    static final int OUT_OF_KEYS_RGB = 0xFFFFFF;
    static final double OUT_OF_KEYS = 0.85;

    /** 谱子里的一个音归第几个按钮弹，-1 = 没有。 */
    interface Slots {
        int slotOf(FollowTrack.Note n);
    }

    /**
     * 琴键条上方的瀑布流：所有声部、整条琴键上的音都落，由上往下渐显，碰到琴键 = 起音。
     * 跟弹的声部：十五键上有的音用按钮的颜色，十五键弹不到的音用白色，落在键上但乐器发不出的音很暗；
     * 其它声部只是一层很透的灰色影子（没有亮边，也不让琴键发光）。不播放时（show = 0）什么都不画。
     */
    static void waterfall(Mesh m, FollowSession s, PianoStrip piano, Slots slots, IntPredicate playable, double show, double top, double bottom, double px) {
        double h = bottom - top;
        double left = piano.left();
        double right = piano.right();
        m.rect(left, top, right, bottom, 0x00060A10, 0x90060A10);
        FollowTrack track = s.track();
        if (track == null || show <= 0.01) {
            return;
        }
        List<FollowTrack.Note> notes = track.notes();
        int part = s.part();
        for (FollowSession.View v : s.views()) {
            int bar = track.barLineAfter(v.tick());
            double reach = track.barTicksAt(v.tick());
            if (bar - v.tick() < reach) { // 小节线
                double y = bottom - (bar - v.tick()) / reach * h;
                int white = KeyboardTheme.withAlpha(0xFFFFFF, (float) (0.45 * show * (y - top) / h));
                m.rect(left, y - px / 2, right, y + px / 2, white, white);
            }
            int from = visibleFrom(track, v.tick());
            for (int layer = 0; layer < 2; layer++) { // 跟弹的声部画在最上面
                for (int i = from; i < notes.size(); i++) {
                    FollowTrack.Note n = notes.get(i);
                    double ahead = (n.startTick() - v.tick()) / n.barTicks();
                    if (ahead >= 1) {
                        if (n.startTick() - v.tick() > maxBar(track, v.tick())) {
                            break;
                        }
                        continue;
                    }
                    if (n.offTick() <= v.tick() || n.key() < 0 || n.key() >= PianoStrip.KEY_COUNT
                            || (layer == 1) != (n.part() == part)) {
                        continue;
                    }
                    int slot = slots.slotOf(n);
                    boolean mine = part < 0 || n.part() == part;
                    int rgb = !mine ? OTHER_PART_RGB : slot >= 0 ? KeyboardTheme.NOTE_ARGB[slot % 7] & 0xFFFFFF : OUT_OF_KEYS_RGB;
                    // 弹不到的音谈不上“错过”，从头到尾都是白的；不然时间一过它就暗成灰色，又和别的乐器混了
                    double strength = show * (part < 0 ? 0.85 : !mine ? OTHER_PART : slot < 0 ? OUT_OF_KEYS
                            : s.state(v.pass(), n) == State.MISSED ? 0.30 : playable.test(n.key()) ? 1 : UNPLAYABLE);
                    double y2 = bottom - Math.max(0, ahead) * h;
                    double y1 = Math.max(top, bottom - (n.offTick() - v.tick()) / n.barTicks() * h);
                    double x1 = piano.keyLeft(n.key());
                    double x2 = piano.keyRight(n.key());
                    double f1 = (y1 - top) / h;
                    double f2 = (y2 - top) / h;
                    m.rect(x1, y1, x2, y2, KeyboardTheme.withAlpha(rgb, (float) (f1 * strength)), KeyboardTheme.withAlpha(rgb, (float) (f2 * strength)));
                    if (!mine) { // 别的乐器只留影子
                        continue;
                    }
                    if (ahead > 0) { // 前沿亮一点，看得清什么时候落到
                        int edge = KeyboardTheme.withAlpha(0xFFFFFF, (float) (0.8 * f2 * strength));
                        m.rect(x1, Math.max(y1, y2 - px * 1.5), x2, y2, edge, edge);
                    } else { // 正在响：琴键上沿发光
                        int light = KeyboardTheme.withAlpha(rgb, (float) strength);
                        m.rect(x1 - px, bottom - px * 2, x2 + px, bottom + px * 2, light, light);
                    }
                }
            }
        }
    }
}
