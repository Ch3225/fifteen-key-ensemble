package io.github.ch3225.fifteenkey.core;

/** 十五键界面用的画布：比 {@link UiCanvas} 多了旋转、小数坐标和带渐变的三角形，动画和跟弹提示要用。 */
public interface KeyboardCanvas extends UiCanvas {
    /** 把整张贴图拉伸画到 (x, y, w, h)，再绕自己的中心顺时针转 degrees 度。坐标和角度都可以是小数。 */
    void textureRotated(String path, float x, float y, float w, float h, float degrees, float alpha);

    /** 同 {@link #fill}，坐标可以是小数。 */
    void fillSmooth(float x1, float y1, float x2, float y2, int argb);

    /**
     * 画一批三角形，颜色（含透明度）在三角形内逐像素插值。不分正反面，都要画出来。
     *
     * @param xy       顶点坐标，x、y 交替，每 3 个顶点一个三角形
     * @param argb     顶点颜色
     * @param vertices 顶点数（数组可能比它长）
     * @param additive true = 颜色叠加（发光），false = 普通半透明
     */
    void triangles(float[] xy, int[] argb, int vertices, boolean additive);

    /** 一个屏幕像素在 GUI 坐标里有多大（界面缩放 3 时是 1/3），用来画抗锯齿的边。 */
    float pixel();
}
