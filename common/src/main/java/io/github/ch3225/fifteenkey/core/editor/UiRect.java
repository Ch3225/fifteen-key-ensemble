package io.github.ch3225.fifteenkey.core.editor;

/** 整数 GUI 坐标的矩形（界面布局用）。宽高为 0 表示不可见。 */
record UiRect(int x, int y, int w, int h) {
    static final UiRect EMPTY = new UiRect(0, 0, 0, 0);

    int right() {
        return x + w;
    }

    int bottom() {
        return y + h;
    }

    boolean isEmpty() {
        return w <= 0 || h <= 0;
    }

    boolean contains(double px, double py) {
        return !isEmpty() && px >= x && px < x + w && py >= y && py < y + h;
    }

    /** 是否完全落在 outer 里。 */
    boolean inside(UiRect outer) {
        return x >= outer.x && y >= outer.y && right() <= outer.right() && bottom() <= outer.bottom();
    }

    /** 两个非空矩形是否有面积重叠。 */
    boolean overlaps(UiRect o) {
        return !isEmpty() && !o.isEmpty() && x < o.right() && o.x < right() && y < o.bottom() && o.y < bottom();
    }

    /** 四边各向内收 d。 */
    UiRect inset(int d) {
        return new UiRect(x + d, y + d, Math.max(0, w - 2 * d), Math.max(0, h - 2 * d));
    }
}
