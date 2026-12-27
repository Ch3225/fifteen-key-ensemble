package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * 下拉列表的弹出层：贴着锚点（下方放得下就在下方，否则放在空间更大的一侧），高度限制在锚点与下方栏/窗口边之间，行数多时可滚动。
 * 点中一行 = 选中并关闭；点在弹出层外 = 关闭（这次点击被吞掉）。
 */
final class Dropdown {
    final UiRect anchor;
    final List<String> items;
    private final IntConsumer onPick;
    private final int rowH;
    private int highlighted;
    private int scroll;
    private UiRect popup = UiRect.EMPTY;
    private int visibleRows;
    private int placedForW = -1, placedForH = -1, placedForFloor = -1;

    Dropdown(UiRect anchor, List<String> items, int selected, int rowH, IntConsumer onPick) {
        this.anchor = anchor;
        this.items = items;
        this.highlighted = Math.max(0, Math.min(items.size() - 1, selected));
        this.rowH = rowH;
        this.onPick = onPick;
    }

    UiRect popup() {
        return popup;
    }

    int scroll() {
        return scroll;
    }

    int visibleRows() {
        return visibleRows;
    }

    /**
     * 按窗口大小确定弹出层位置（需要画布量文字宽度）。
     *
     * @param floor 弹出层（含阴影）不得越过的下边界 y（下方栏的上沿）；也不超出窗口
     */
    void place(ScoreCanvas c, int winW, int winH, int floor) {
        floor = Math.min(floor, winH - 2);
        if (placedForW == winW && placedForH == winH && placedForFloor == floor && !popup.isEmpty()) return;
        placedForW = winW;
        placedForH = winH;
        placedForFloor = floor;
        int n = Math.max(1, items.size());
        // 锚点下方到下边界、上方到窗口顶端各放得下几行（弹出层 = 行数 × 行高 + 2，与锚点隔 1，外面还有 1 像素阴影）
        int below = (floor - 1 - (anchor.bottom() + 1) - 2) / rowH;
        int above = (anchor.y() - 1 - 3 - 2) / rowH;
        // 下方放得下全部就往下；否则往空间更大的一侧（上方更大则向上）
        boolean down = below >= n || below >= above;
        int rows = Math.max(1, Math.min(n, down ? below : above));
        visibleRows = rows;
        int maxText = 0;
        for (String s : items) maxText = Math.max(maxText, c.textWidth(s));
        int bar = n > rows ? 4 : 0;
        int w = Math.max(anchor.w(), maxText + 10 + bar);
        w = Math.min(w, winW - 4);
        int x = Math.max(2, Math.min(anchor.x(), winW - 2 - w));
        int h = rows * rowH + 2;
        int y = down ? anchor.bottom() + 1 : anchor.y() - 1 - h;
        y = Math.max(2, Math.min(y, floor - 1 - h));
        popup = new UiRect(x, y, w, h);
        ensureVisible(highlighted);
    }

    private void ensureVisible(int i) {
        if (i < scroll) scroll = i;
        if (i >= scroll + visibleRows) scroll = i - visibleRows + 1;
        clampScroll();
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(Math.max(0, items.size() - visibleRows), scroll));
    }

    /** 第 i 项所在的行矩形（不可见时为空）。 */
    UiRect rowRect(int i) {
        int r = i - scroll;
        if (r < 0 || r >= visibleRows || popup.isEmpty()) return UiRect.EMPTY;
        int bar = items.size() > visibleRows ? 4 : 0;
        return new UiRect(popup.x() + 1, popup.y() + 1 + r * rowH, popup.w() - 2 - bar, rowH);
    }

    /** 点击：返回 true = 应关闭弹出层。 */
    boolean click(double mx, double my) {
        if (!popup.contains(mx, my)) return true;
        for (int i = scroll; i < Math.min(items.size(), scroll + visibleRows); i++) {
            if (rowRect(i).contains(mx, my)) {
                onPick.accept(i);
                return true;
            }
        }
        return false;
    }

    void scrollBy(int rows) {
        scroll += rows;
        clampScroll();
    }

    /** 方向键移动高亮、Enter 选中。返回 true = 应关闭弹出层。 */
    boolean key(int key) {
        if (key == Keys.UP || key == Keys.DOWN) {
            highlighted = Math.max(0, Math.min(items.size() - 1, highlighted + (key == Keys.UP ? -1 : 1)));
            ensureVisible(highlighted);
            return false;
        }
        if (key == Keys.ENTER || key == Keys.KP_ENTER) {
            if (!items.isEmpty()) onPick.accept(highlighted);
            return true;
        }
        return false;
    }

    void draw(ScoreCanvas c, int mx, int my) {
        if (popup.isEmpty()) return;
        c.fill(popup.x() - 1, popup.y() - 1, popup.right() + 1, popup.bottom() + 1, 0x66000000);
        c.fill(popup.x(), popup.y(), popup.right(), popup.bottom(), UiTheme.POPUP_BG);
        Gfx.outline(c, popup, UiTheme.SEPARATOR);
        for (int i = scroll; i < Math.min(items.size(), scroll + visibleRows); i++) {
            UiRect r = rowRect(i);
            boolean hover = r.contains(mx, my);
            if (i == highlighted) c.fill(r.x(), r.y(), r.right(), r.bottom(), UiTheme.ROW_SELECTED);
            else if (hover) c.fill(r.x(), r.y(), r.right(), r.bottom(), UiTheme.ROW_HOVER);
            if (i == highlighted) c.fill(r.x(), r.y(), r.x() + 2, r.bottom(), UiTheme.ACCENT);
            Gfx.textLeft(c, items.get(i), r, 4, i == highlighted ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY);
        }
        if (items.size() > visibleRows) {
            int trackY = popup.y() + 1, trackH = popup.h() - 2;
            int thumbH = Math.max(6, trackH * visibleRows / items.size());
            int maxScroll = items.size() - visibleRows;
            int thumbY = trackY + (trackH - thumbH) * scroll / Math.max(1, maxScroll);
            c.fill(popup.right() - 4, trackY, popup.right() - 1, trackY + trackH, UiTheme.WELL);
            c.fill(popup.right() - 4, thumbY, popup.right() - 1, thumbY + thumbH, UiTheme.SCROLLBAR);
        }
    }
}
