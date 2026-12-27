package io.github.ch3225.fifteenkey.core.stage;

/** {@link StageModel} 的输出端：一次一个四边形（游戏里写进顶点缓冲，离线预览里收集起来）。 */
public interface StageCanvas {
    /**
     * 画一个四边形。
     *
     * @param xyz  四个角（从外面看：左下、右下、右上、左上），单位是 1/16 格
     * @param u0   左边的贴图坐标（0..1）；v0 = 上边，u1 = 右边，v1 = 下边
     * @param nx   朝外的法线
     * @param rgb  叠在贴图上的颜色（0xFFFFFF = 原样）
     * @param glow 自发光 0..1（1 = 不受环境光影响）
     */
    void quad(float[] xyz, float u0, float v0, float u1, float v1, float nx, float ny, float nz, int rgb, float glow);
}
