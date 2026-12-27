package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

/** 绘制小工具：扁平圆角块、量宽截断的文字、简单图标（三角、叉、箭头）、按框缩放的乐谱字形。 */
final class Gfx {
    static final String ELLIPSIS = "…";

    private Gfx() {
    }

    /** 四角各缺 1 像素的扁平块（看起来是小圆角）。 */
    static void block(ScoreCanvas c, UiRect r, int argb) {
        if (r.isEmpty()) return;
        if (r.w() < 3 || r.h() < 3) {
            c.fill(r.x(), r.y(), r.right(), r.bottom(), argb);
            return;
        }
        c.fill(r.x() + 1, r.y(), r.right() - 1, r.y() + 1, argb);
        c.fill(r.x(), r.y() + 1, r.right(), r.bottom() - 1, argb);
        c.fill(r.x() + 1, r.bottom() - 1, r.right() - 1, r.bottom(), argb);
    }

    /** 1 像素边框（同样缺角）。 */
    static void outline(ScoreCanvas c, UiRect r, int argb) {
        if (r.isEmpty()) return;
        c.fill(r.x() + 1, r.y(), r.right() - 1, r.y() + 1, argb);
        c.fill(r.x() + 1, r.bottom() - 1, r.right() - 1, r.bottom(), argb);
        c.fill(r.x(), r.y() + 1, r.x() + 1, r.bottom() - 1, argb);
        c.fill(r.right() - 1, r.y() + 1, r.right(), r.bottom() - 1, argb);
    }

    /** 宽度不超过 maxW 的文字：放不下时从后面截断并加 "…"；连 "…" 都放不下时为空串。 */
    static String fit(ScoreCanvas c, String s, int maxW) {
        if (s == null || s.isEmpty() || maxW <= 0) return "";
        if (c.textWidth(s) <= maxW) return s;
        if (c.textWidth(ELLIPSIS) > maxW) return "";
        int n = s.codePointCount(0, s.length());
        int lo = 0, hi = n;
        // 二分：最多保留多少个码点
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            String t = s.substring(0, s.offsetByCodePoints(0, mid)) + ELLIPSIS;
            if (c.textWidth(t) <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, s.offsetByCodePoints(0, lo)).stripTrailing() + ELLIPSIS;
    }

    /** 在框 r 内左对齐、垂直居中画文字（自动截断）。返回实际画出的宽度。 */
    static int textLeft(ScoreCanvas c, String s, UiRect r, int pad, int argb) {
        String t = fit(c, s, r.w() - 2 * pad);
        if (!t.isEmpty()) c.text(t, r.x() + pad, r.y() + UiTheme.textDy(r.h()), argb);
        return c.textWidth(t);
    }

    /** 在框 r 内水平、垂直居中画文字（自动截断）。 */
    static void textCenter(ScoreCanvas c, String s, UiRect r, int argb) {
        String t = fit(c, s, r.w() - 2);
        if (t.isEmpty()) return;
        int w = c.textWidth(t);
        c.text(t, r.x() + (r.w() - w) / 2, r.y() + UiTheme.textDy(r.h()), argb);
    }

    /** 在框 r 内右对齐画文字（自动截断）。 */
    static void textRight(ScoreCanvas c, String s, UiRect r, int pad, int argb) {
        String t = fit(c, s, r.w() - 2 * pad);
        if (t.isEmpty()) return;
        c.text(t, r.right() - pad - c.textWidth(t), r.y() + UiTheme.textDy(r.h()), argb);
    }

    /** 实心三角形（用退化四边形画）。 */
    static void triangle(ScoreCanvas c, float x1, float y1, float x2, float y2, float x3, float y3, int argb) {
        c.quad(x1, y1, x2, y2, x3, y3, x3, y3, argb);
    }

    /** 框内居中的朝上/朝下三角（▲▼）。 */
    static void arrowUpDown(ScoreCanvas c, UiRect r, boolean up, int argb) {
        float size = Math.max(3, Math.min(r.w(), r.h()) * 0.5f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        float hw = size / 2f, hh = size * 0.45f;
        if (up) triangle(c, cx - hw, cy + hh, cx + hw, cy + hh, cx, cy - hh, argb);
        else triangle(c, cx - hw, cy - hh, cx + hw, cy - hh, cx, cy + hh, argb);
    }

    /** 框内居中的叉（✕）。 */
    static void cross(ScoreCanvas c, UiRect r, int argb) {
        float size = Math.max(3, Math.min(r.w(), r.h()) * 0.45f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f, h = size / 2f, t = Math.max(0.6f, size * 0.12f);
        c.quad(cx - h - t, cy - h + t, cx - h + t, cy - h - t, cx + h + t, cy + h - t, cx + h - t, cy + h + t, argb);
        c.quad(cx + h - t, cy - h - t, cx + h + t, cy - h + t, cx - h + t, cy + h + t, cx - h - t, cy + h - t, argb);
    }

    /** 播放（▶）。 */
    static void play(ScoreCanvas c, UiRect r, int argb) {
        float size = Math.max(4, Math.min(r.w(), r.h()) * 0.55f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        triangle(c, cx - size * 0.4f, cy - size / 2f, cx - size * 0.4f, cy + size / 2f, cx + size * 0.5f, cy, argb);
    }

    /** 停止（■）。 */
    static void stop(ScoreCanvas c, UiRect r, int argb) {
        float size = Math.max(3, Math.min(r.w(), r.h()) * 0.45f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        c.rect(cx - size / 2f, cy - size / 2f, size, size, argb);
    }

    /** 暂停（⏸）：两条竖杠。 */
    static void pause(ScoreCanvas c, UiRect r, int argb) {
        float size = Math.max(4, Math.min(r.w(), r.h()) * 0.5f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        float bar = Math.max(1.5f, size * 0.3f);
        c.rect(cx - size / 2f, cy - size / 2f, bar, size, argb);
        c.rect(cx + size / 2f - bar, cy - size / 2f, bar, size, argb);
    }

    /** 循环（🔁）：一个方框环，右上和左下各有一个顺时针方向的箭头（对中心点对称）。 */
    static void loop(ScoreCanvas c, UiRect r, int argb) {
        float size = Math.max(7, Math.min(r.w(), r.h()) * 0.62f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        float t = Math.max(1f, Math.round(size * 0.13f));
        float a = size / 2f, b = size * 0.3f, head = Math.max(2f, size * 0.2f);
        for (int k = 0; k < 2; k++) {
            float m = k == 0 ? 1 : -1; // k = 1：整个图形绕中心转 180°
            // 上边（k = 1 时是下边）：整条
            rectM(c, cx, cy, m, -a, -b - t / 2f, a, -b + t / 2f, argb);
            // 右边（k = 1 时是左边）：从上边往下到中线，接一个尖朝下的箭头
            rectM(c, cx, cy, m, a - t, -b - t / 2f, a, 0, argb);
            float hx = a - t / 2f;
            triangle(c, cx + m * (hx - head), cy, cx + m * (hx + head), cy, cx + m * hx, cy + m * head, argb);
        }
    }

    /** 以 (cx, cy) 为中心、m = ±1 点对称地画一个矩形（u0..u1, v0..v1 是 m = 1 时相对中心的范围）。 */
    private static void rectM(ScoreCanvas c, float cx, float cy, float m, float u0, float v0, float u1, float v1, int argb) {
        float x0 = cx + m * u0, x1 = cx + m * u1, y0 = cy + m * v0, y1 = cy + m * v1;
        c.rect(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0), argb);
    }

    /** 撤销/重做：一个弯回来的箭头（横杠 + 竖杠 + 三角箭头）。 */
    static void undoArrow(ScoreCanvas c, UiRect r, boolean redo, int argb) {
        float size = Math.max(5, Math.min(r.w(), r.h()) * 0.6f);
        float cx = r.x() + r.w() / 2f, cy = r.y() + r.h() / 2f;
        float t = Math.max(1f, Math.round(size * 0.16f));
        // 以撤销（↩，箭头尖朝左）为准画，重做左右镜像
        float half = size / 2f, barY = cy - size * 0.18f;
        float headLen = size * 0.36f, headH = size * 0.32f;
        float vLen = size * 0.5f;
        float[][] rects = {
                {-half + headLen, barY - t / 2f, half - (-half + headLen), t},   // 上横杠
                {half - t, barY - t / 2f, t, vLen},                              // 右竖杠
                {-half * 0.2f, barY - t / 2f + vLen - t, half + half * 0.2f, t}  // 下横杠
        };
        for (float[] q : rects) {
            float x0 = redo ? -(q[0] + q[2]) : q[0];
            c.rect(cx + x0, q[1], q[2], q[3], argb);
        }
        float m = redo ? -1 : 1;
        triangle(c, cx - m * half, barY, cx + m * (-half + headLen), barY - headH,
                cx + m * (-half + headLen), barY + headH, argb);
    }

    /** 下拉箭头（小 ▼）。 */
    static void caret(ScoreCanvas c, float cx, float cy, float size, int argb) {
        triangle(c, cx - size / 2f, cy - size / 4f, cx + size / 2f, cy - size / 4f, cx, cy + size / 4f, argb);
    }

    /**
     * 画乐谱字形：staffSpace 为 s，字形包围盒在框 r 里居中。
     */
    static void glyphCentered(ScoreCanvas c, Glyph g, UiRect r, float s, int argb) {
        float gw = (g.right() - g.left()) * s, gh = (g.top() - g.bottom()) * s;
        float x = r.x() + (r.w() - gw) / 2f - g.left() * s;
        float y = r.y() + (r.h() - gh) / 2f + g.top() * s;
        c.glyph(g, x, y, s, argb);
    }
}
