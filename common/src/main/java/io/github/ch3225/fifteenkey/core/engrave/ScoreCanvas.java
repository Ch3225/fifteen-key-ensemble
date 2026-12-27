package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.UiCanvas;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;

/**
 * 乐谱排版用的绘图接口：在 UiCanvas 之上增加浮点坐标的字形、矩形、四边形、缩放文字与裁剪。
 * 坐标均为 GUI 坐标（y 轴向下），颜色为 ARGB。
 */
public interface ScoreCanvas extends UiCanvas {
    /**
     * 画字形。(x, y) 是字形「原点」在屏幕上的位置（SMuFL 基线原点，屏幕 y 向下）；
     * staffSpace 是屏幕上相邻两条谱线的间距（GUI 像素）。argb 用来给白色字形着色。
     */
    void glyph(Glyph glyph, float x, float y, float staffSpace, int argb);

    /** 填充矩形。 */
    void rect(float x, float y, float w, float h, int argb);

    /** 填充凸四边形（符杠、连线片段）；顶点按顺时针或逆时针依次给出。 */
    void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb);

    /** 按比例缩放的文字，(x, y) 为文字左上角。 */
    void textScaled(String text, float x, float y, float scale, int argb);

    /** 压入裁剪矩形（与当前裁剪求交）。 */
    void pushClip(int x, int y, int w, int h);

    /** 弹出最近一次 pushClip。 */
    void popClip();

    /**
     * 每个 GUI 像素对应的物理像素数，调用方可以据此选出正好是整数个物理像素的尺寸
     * （例如谱线间距取 {@code Math.round(s * pixelScale()) / pixelScale()}，五条谱线才会等距等粗）。
     * 默认 1。
     */
    default float pixelScale() {
        return 1f;
    }
}
