package io.github.ch3225.fifteenkey.core.engrave;

/** 轴对齐矩形（GUI 像素，y 向下）。 */
public record Rect(float x, float y, float w, float h) {
    public float right() {
        return x + w;
    }

    public float bottom() {
        return y + h;
    }

    public float centerX() {
        return x + w / 2f;
    }

    public float centerY() {
        return y + h / 2f;
    }

    public boolean contains(float px, float py) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }
}
