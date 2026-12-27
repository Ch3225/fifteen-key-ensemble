package io.github.ch3225.fifteenkey.core;

import java.util.Arrays;

/**
 * 攒一批带顶点颜色的三角形，一次画出去（{@link KeyboardCanvas#triangles}）。颜色在三角形内逐像素插值，渐变就靠它。
 * 角度一律是"十二点 = 0°，顺时针"。
 */
final class Mesh {
    private float[] xy = new float[8192];
    private int[] argb = new int[4096];
    private int n;

    private void vertex(double x, double y, int color) {
        if (n == argb.length) {
            argb = Arrays.copyOf(argb, n * 2);
            xy = Arrays.copyOf(xy, n * 4);
        }
        xy[n * 2] = (float) x;
        xy[n * 2 + 1] = (float) y;
        argb[n++] = color;
    }

    void tri(double x1, double y1, int c1, double x2, double y2, int c2, double x3, double y3, int c3) {
        vertex(x1, y1, c1);
        vertex(x2, y2, c2);
        vertex(x3, y3, c3);
    }

    void quad(double x1, double y1, int c1, double x2, double y2, int c2,
              double x3, double y3, int c3, double x4, double y4, int c4) {
        tri(x1, y1, c1, x2, y2, c2, x3, y3, c3);
        tri(x1, y1, c1, x3, y3, c3, x4, y4, c4);
    }

    /** 上下两种颜色的矩形。 */
    void rect(double x1, double y1, double x2, double y2, int top, int bottom) {
        quad(x1, y1, top, x2, y1, top, x2, y2, bottom, x1, y2, bottom);
    }

    /** 粗 w 的线段，两端可以不同色；两侧各有一条 soft 宽的羽化边（传一个屏幕像素就是抗锯齿，传大一点就是柔光）。 */
    void line(double x1, double y1, double x2, double y2, double w, int c1, int c2, double soft) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.hypot(dx, dy);
        if (len < 1e-6) {
            return;
        }
        double nx = -dy / len;
        double ny = dx / len;
        double in = Math.max(0, (w - soft) / 2);
        double out = in + soft;
        int e1 = c1 & 0xFFFFFF;
        int e2 = c2 & 0xFFFFFF;
        quad(x1 + nx * in, y1 + ny * in, c1, x2 + nx * in, y2 + ny * in, c2,
                x2 - nx * in, y2 - ny * in, c2, x1 - nx * in, y1 - ny * in, c1);
        for (int s = -1; s <= 1; s += 2) {
            quad(x1 + s * nx * in, y1 + s * ny * in, c1, x2 + s * nx * in, y2 + s * ny * in, c2,
                    x2 + s * nx * out, y2 + s * ny * out, e2, x1 + s * nx * out, y1 + s * ny * out, e1);
        }
    }

    void flush(KeyboardCanvas c, boolean additive) {
        if (n > 0) {
            c.triangles(xy, argb, n, additive);
            n = 0;
        }
    }

    // =========================================================== 圆角方块

    /** 圆角正方形（半边长 half、圆角半径 corner）的边界在某个方向上离中心多远。sin、cos 是方向的分量。 */
    static double rim(double half, double corner, double sin, double cos) {
        double ax = Math.abs(sin);
        double ay = Math.abs(cos);
        double t = half / Math.max(ax, ay);
        double inner = half - corner;
        if (Math.min(ax, ay) * t <= inner) {
            return t;
        }
        double p = (ax + ay) * inner; // 方向与圆角圆心的点积
        return p + Math.sqrt(Math.max(0, p * p - 2 * inner * inner + corner * corner));
    }

    /** 沿圆角方块边界取样用的角度：每 5° 一个，再加上直边和圆角的交界（保证直边是直的）。0 和 360 都在里面。 */
    static double[] rimAngles(double half, double corner) {
        double a = Math.toDegrees(Math.atan2(half - corner, half));
        double[] out = new double[73 + 8];
        int k = 0;
        for (int i = 0; i <= 72; i++) {
            out[k++] = i * 5;
        }
        for (int q = 0; q < 4; q++) {
            out[k++] = q * 90 + a;
            out[k++] = q * 90 + 90 - a;
        }
        Arrays.sort(out);
        return out;
    }

    /** 实心圆角方块。 */
    void roundRect(double cx, double cy, double half, double corner, double[] angles, int color) {
        for (int i = 1; i < angles.length; i++) {
            double[] p = point(cx, cy, half, corner, angles[i - 1]);
            double[] q = point(cx, cy, half, corner, angles[i]);
            tri(cx, cy, color, p[0], p[1], color, q[0], q[1], color);
        }
    }

    /** 圆角方块的描边：外沿在 half，向内 w 宽，内外各羽化一个 px。 */
    void ring(double cx, double cy, double half, double corner, double w, double[] angles, int color, double px) {
        double[] insets = {-px / 2, px / 2, w - px / 2, w + px / 2};
        int clear = color & 0xFFFFFF;
        int[] colors = {clear, color, color, clear};
        for (int b = 0; b < 3; b++) {
            double h1 = half - insets[b];
            double h2 = half - insets[b + 1];
            for (int i = 1; i < angles.length; i++) {
                double[] p1 = point(cx, cy, h1, corner - insets[b], angles[i - 1]);
                double[] q1 = point(cx, cy, h1, corner - insets[b], angles[i]);
                double[] p2 = point(cx, cy, h2, corner - insets[b + 1], angles[i - 1]);
                double[] q2 = point(cx, cy, h2, corner - insets[b + 1], angles[i]);
                quad(p1[0], p1[1], colors[b], q1[0], q1[1], colors[b], q2[0], q2[1], colors[b + 1], p2[0], p2[1], colors[b + 1]);
            }
        }
    }

    /** 圆角方块外面的一圈柔光：紧贴边缘处是 color，向外 w 处全透明。 */
    void halo(double cx, double cy, double half, double corner, double w, double[] angles, int color) {
        int mid = (color >>> 24) * 2 / 7 << 24 | color & 0xFFFFFF; // 先快后慢地暗下去
        for (int i = 1; i < angles.length; i++) {
            double[][] p = new double[3][];
            double[][] q = new double[3][];
            for (int j = 0; j < 3; j++) {
                double out = w * j * 0.5;
                p[j] = point(cx, cy, half + out, corner + out, angles[i - 1]);
                q[j] = point(cx, cy, half + out, corner + out, angles[i]);
            }
            quad(p[0][0], p[0][1], color, q[0][0], q[0][1], color, q[1][0], q[1][1], mid, p[1][0], p[1][1], mid);
            quad(p[1][0], p[1][1], mid, q[1][0], q[1][1], mid, q[2][0], q[2][1], color & 0xFFFFFF, p[2][0], p[2][1], color & 0xFFFFFF);
        }
    }

    /** 圆角方块边界上 deg 方向的点。 */
    static double[] point(double cx, double cy, double half, double corner, double deg) {
        double a = Math.toRadians(deg);
        double s = Math.sin(a);
        double c = Math.cos(a);
        double r = rim(half, Math.max(0, corner), s, c);
        return new double[]{cx + r * s, cy - r * c};
    }
}
