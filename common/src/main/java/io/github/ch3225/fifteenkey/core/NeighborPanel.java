package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowSession;

import java.util.List;

/**
 * 十五键界面右边的名单：周围在演奏的声部和玩家，各自的图形，谁弹谁的图形就亮一下。点名字打开 / 关掉，点图形换一种。
 * 右边太窄（4:3 的小窗口）时只剩一列图形，名字在悬停提示里。没有人在演奏时什么都不画。
 */
final class NeighborPanel {
    private static final int ROW = 12;
    private static final int TITLE = 12;
    private static final int ICON = 14;
    private static final int MIN_NAMED = 58;
    private static final int MAX_WIDTH = 120;

    private final Neighbors neighbors;
    private final FollowSession session;
    private int x;
    private int y;
    private int w;
    private int height;
    private boolean named;
    private int scroll;

    NeighborPanel(Neighbors neighbors, FollowSession session) {
        this.neighbors = neighbors;
        this.session = session;
    }

    /** 名单可以用的地方：从 left 到 right，从 top 到 bottom。 */
    void layout(int left, int right, int top, int bottom) {
        named = right - left >= MIN_NAMED;
        w = named ? Math.min(MAX_WIDTH, right - left) : ICON;
        x = right - w;
        y = top;
        height = Math.max(0, bottom - top);
    }

    private int titleH() {
        return named ? TITLE : 0;
    }

    private int visible() {
        return Math.min(neighbors.sources().size(), Math.max(0, (height - titleH() - 2) / ROW));
    }

    private Neighbors.Source at(double mx, double my) {
        int row = (int) Math.floor((my - y - titleH() - 1) / ROW);
        return mx < x || mx >= x + w || row < 0 || row >= visible() ? null : neighbors.sources().get(row + scroll);
    }

    private boolean onIcon(double mx) {
        return named && mx < x + ICON;
    }

    private String name(UiCanvas c, Neighbors.Source s) {
        return s.part < 0 ? s.name : session.track() == null ? "" : FollowBar.partName(c, session.track(), s.part);
    }

    void render(KeyboardCanvas c, Mesh m, int mx, int my) {
        List<Neighbors.Source> all = neighbors.sources();
        int rows = visible();
        if (rows == 0) {
            return;
        }
        scroll = Math.max(0, Math.min(scroll, all.size() - rows));
        c.fill(x, y, x + w, y + titleH() + rows * ROW + 2, KeyboardTheme.NEIGHBOR_BG);
        if (named) {
            c.text(FifteenKeyboard.fit(c, c.translate("fifteen_key_ensemble.neighbors"), w - 6), x + 4, y + 3, KeyboardTheme.COLOR_HINT);
        }
        Neighbors.Source hover = at(mx, my);
        for (int i = 0; i < rows; i++) {
            Neighbors.Source s = all.get(i + scroll);
            int ry = y + titleH() + 1 + i * ROW;
            if (s == hover) {
                c.fill(onIcon(mx) ? x : named ? x + ICON : x, ry, onIcon(mx) ? x + ICON : x + w, ry + ROW, 0x33FFFFFF);
            }
            double cx = x + ICON / 2.0;
            double cy = ry + ROW / 2.0;
            if (s.shape() >= 0) {
                int rgb = KeyboardTheme.mix(0xB8C4D0, 0xFFFFFF, s.lit());
                Neighbors.glyph(m, s.shape(), cx, cy, 3.2 + 0.9 * s.lit(), KeyboardTheme.withAlpha(rgb, 1), c.pixel());
            } else {
                int dim = KeyboardTheme.withAlpha(0xFFFFFF, (float) (0.35 + 0.4 * s.lit()));
                m.rect(cx - 2.5, cy - 0.5, cx + 2.5, cy + 0.5, dim, dim);
            }
            if (named) {
                c.text(FifteenKeyboard.fit(c, name(c, s), w - ICON - 4), x + ICON + 1, ry + 2,
                        s.shape() >= 0 ? KeyboardTheme.WIDGET_TEXT : KeyboardTheme.COLOR_DISABLED);
            }
        }
        m.flush(c, false);
        if (rows < all.size()) { // 右边的滚动条
            int h = rows * ROW;
            int barH = Math.max(6, h * rows / all.size());
            int off = (h - barH) * scroll / (all.size() - rows);
            c.fill(x + w - 2, y + titleH() + 1 + off, x + w - 1, y + titleH() + 1 + off + barH, 0xAAFFFFFF);
        }
    }

    boolean click(double mx, double my) {
        Neighbors.Source s = at(mx, my);
        if (s == null) {
            return false;
        }
        if (onIcon(mx) && s.shape() >= 0) {
            neighbors.nextShape(s);
        } else {
            neighbors.toggle(s);
        }
        return true;
    }

    boolean scroll(double mx, double my, double delta) {
        if (at(mx, my) == null) {
            return false;
        }
        scroll -= (int) Math.signum(delta);
        return true;
    }

    /** 悬停说明；不在名单上时 null。 */
    String tooltip(UiCanvas c, int mx, int my) {
        Neighbors.Source s = at(mx, my);
        if (s == null) {
            return null;
        }
        String key = s.shape() < 0 && neighbors.isFull() ? "fifteen_key_ensemble.neighbors.full"
                : onIcon(mx) && s.shape() >= 0 ? "fifteen_key_ensemble.neighbors.shape" : "fifteen_key_ensemble.neighbors.toggle";
        return (named ? "" : name(c, s) + " — ") + c.translate(key);
    }
}
