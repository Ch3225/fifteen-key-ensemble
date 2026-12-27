package io.github.ch3225.fifteenkey.core;

/**
 * 每个 Minecraft 版本各自实现的最小绘图接口。
 * 坐标都是 GUI 坐标；颜色一律 ARGB（必须带 alpha，1.21.6+ 不带 alpha 会画不出来）。
 */
public interface UiCanvas {
    /** 把整张贴图拉伸画到 (x, y, w, h)。path 相对于 assets/fifteen_key_ensemble/，例如 "textures/gui/button/red_normal.png"。 */
    void texture(String path, int x, int y, int w, int h, float alpha);

    void fill(int x1, int y1, int x2, int y2, int argb);

    void text(String text, int x, int y, int argb);

    int textWidth(String text);

    /** 语言文件里的原文，不做格式化（里面的 % 就是 %）；找不到时返回 key 本身。参数由调用的地方自己填。 */
    String translate(String key);
}
