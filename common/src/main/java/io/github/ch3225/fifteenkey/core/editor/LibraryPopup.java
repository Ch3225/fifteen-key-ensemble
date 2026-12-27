package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

import java.util.List;
import java.util.UUID;

/**
 * “曲库”弹出列表（决策 #47、#48）：贴在下方栏“曲库”按钮的上方。第一行是名字和占用（“我的曲库 3/20”），第二行是一句说明，
 * 下面一首一行：标题、“第 2 版 · 3 个声部”、行尾一个 ×。点一行 = 把这首取到手里这张还没写东西的总谱上；
 * 3 秒内点两次 × = 从曲库里拿掉。点在列表外 = 关闭。内容每帧从宿主读，曲库变了列表跟着变。
 */
final class LibraryPopup {
    /** 第一次点 × 之后，多久之内再点才算数。 */
    static final long ARM_NANOS = 3_000_000_000L;
    /** 名字行、说明行。 */
    private static final int HEAD_ROWS = 2;
    private static final int MAX_W = 260;

    private final ScoreEditorUi ui;
    private final Button anchor;
    private final int rowH;
    private UiRect popup = UiRect.EMPTY;
    private int scroll;
    private int visibleRows = 1;
    private List<LibraryView.Entry> rows = List.of();
    private UUID armed;
    private long armedUntil;

    LibraryPopup(ScoreEditorUi ui, Button anchor, int rowH) {
        this.ui = ui;
        this.anchor = anchor;
        this.rowH = rowH;
    }

    UiRect popup() {
        return popup;
    }

    int visibleRows() {
        return visibleRows;
    }

    List<LibraryView.Entry> rows() {
        return rows;
    }

    /** 这一行的 × 是不是点过一次、等着第二次。 */
    boolean armed(UUID piece) {
        return piece != null && piece.equals(armed) && ui.now() - armedUntil < 0;
    }

    private String detail(LibraryView.Entry e) {
        return ui.tr("fifteen_key_ensemble.editor.library.row").replace("{0}", Integer.toString(e.rev()))
                .replace("{1}", Integer.toString(e.parts()));
    }

    private String title(LibraryView.Entry e) {
        return e.readable() ? e.title() : ui.tr("fifteen_key_ensemble.editor.library.unreadable");
    }

    private String header(LibraryView v) {
        return ui.tr("fifteen_key_ensemble.editor.library.header") + " " + rows.size() + "/" + v.slots();
    }

    private String hint() {
        if (rows.isEmpty()) return ui.tr("fifteen_key_ensemble.editor.library.empty");
        return ui.tr(ui.canTake() ? "fifteen_key_ensemble.editor.library.hint_take"
                : "fifteen_key_ensemble.editor.library.hint_not_blank");
    }

    /**
     * 每帧调用：按现在的曲库和窗口大小确定位置（要画布量文字宽度）。
     *
     * @param top   弹出层不得越过的上边界 y（工具栏的下沿）
     * @param floor 弹出层（含阴影）不得越过的下边界 y（下方栏的上沿）
     */
    void place(ScoreCanvas c, int winW, int top, int floor) {
        LibraryView v = ui.library();
        rows = v.pieces();
        UiRect a = anchor.rect;
        // 工具栏和下方栏之间放得下几行（弹出层 = 行数 × 行高 + 2，上下各留 1 像素阴影和 1 像素空隙）
        int room = (floor - 1 - top - 2 - 2) / rowH - HEAD_ROWS;
        visibleRows = Math.max(1, Math.min(Math.max(1, rows.size()), room));
        clampScroll();
        int bar = rows.size() > visibleRows ? 4 : 0;
        int w = Math.max(c.textWidth(header(v)), c.textWidth(hint())) + 10;
        for (LibraryView.Entry e : rows) {
            w = Math.max(w, 4 + c.textWidth(title(e)) + 12 + c.textWidth(detail(e)) + 4 + rowH + bar);
        }
        w = Math.max(w, a.w());
        w = Math.max(0, Math.min(w, Math.min(MAX_W, winW - 4)));
        int h = (HEAD_ROWS + visibleRows) * rowH + 2;
        int x = Math.max(2, Math.min(a.right() - w, winW - 2 - w));
        int y = Math.max(Math.min(top + 2, floor - 1 - h), floor - 1 - h);
        popup = new UiRect(x, y, w, h);
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows), scroll));
    }

    /** 第 i 首所在的行（不含行尾的 ×；不可见时为空）。 */
    UiRect rowRect(int i) {
        int r = i - scroll;
        if (r < 0 || r >= visibleRows || i >= rows.size() || popup.isEmpty()) return UiRect.EMPTY;
        int bar = rows.size() > visibleRows ? 4 : 0;
        return new UiRect(popup.x() + 1, popup.y() + 1 + (HEAD_ROWS + r) * rowH, popup.w() - 2 - bar - rowH, rowH);
    }

    /** 第 i 首行尾的 ×（不可见时为空）。 */
    UiRect removeRect(int i) {
        UiRect r = rowRect(i);
        return r.isEmpty() ? UiRect.EMPTY : new UiRect(r.right(), r.y(), rowH, rowH);
    }

    /** 点击：返回 true = 应关闭弹出层。 */
    boolean click(double mx, double my) {
        if (!popup.contains(mx, my)) return true;
        for (int i = scroll; i < Math.min(rows.size(), scroll + visibleRows); i++) {
            LibraryView.Entry e = rows.get(i);
            if (removeRect(i).contains(mx, my)) {
                removeClicked(e);
                return false;
            }
            if (rowRect(i).contains(mx, my)) return ui.takeFromLibrary(e);
        }
        return false;
    }

    private void removeClicked(LibraryView.Entry e) {
        long now = ui.now();
        if (armed(e.id())) {
            armed = null;
            ui.removeFromLibrary(e);
        } else {
            armed = e.id();
            armedUntil = now + ARM_NANOS;
            ui.status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.library.remove_confirm", "", now, ARM_NANOS);
        }
    }

    void scrollBy(int n) {
        scroll += n;
        clampScroll();
    }

    void draw(ScoreCanvas c, int mx, int my) {
        if (popup.isEmpty()) return;
        LibraryView v = ui.library();
        c.fill(popup.x() - 1, popup.y() - 1, popup.right() + 1, popup.bottom() + 1, 0x66000000);
        c.fill(popup.x(), popup.y(), popup.right(), popup.bottom(), UiTheme.POPUP_BG);
        Gfx.outline(c, popup, UiTheme.SEPARATOR);
        UiRect head = new UiRect(popup.x() + 1, popup.y() + 1, popup.w() - 2, rowH);
        Gfx.textLeft(c, header(v), head, 4, rows.size() >= v.slots() ? UiTheme.WARN : UiTheme.TEXT);
        UiRect hintRect = new UiRect(head.x(), head.bottom(), head.w(), rowH);
        Gfx.textLeft(c, hint(), hintRect, 4, UiTheme.TEXT_SECONDARY);
        c.fill(popup.x() + 1, hintRect.bottom() - 1, popup.right() - 1, hintRect.bottom(), UiTheme.SEPARATOR);
        boolean canTake = ui.canTake();
        for (int i = scroll; i < Math.min(rows.size(), scroll + visibleRows); i++) {
            LibraryView.Entry e = rows.get(i);
            UiRect r = rowRect(i), x = removeRect(i);
            boolean overX = x.contains(mx, my);
            boolean takeable = canTake && e.readable();
            if (takeable && r.contains(mx, my)) c.fill(r.x(), r.y(), r.right(), r.bottom(), UiTheme.ROW_HOVER);
            String detail = detail(e);
            int dw = c.textWidth(detail) + 4;
            int titleColor = !e.readable() ? UiTheme.WARN : takeable ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY;
            Gfx.textLeft(c, title(e), new UiRect(r.x(), r.y(), Math.max(0, r.w() - dw - 4), r.h()), 4, titleColor);
            Gfx.textRight(c, detail, r, 4, UiTheme.TEXT_DISABLED);
            boolean arm = armed(e.id());
            UiRect box = new UiRect(x.x() + 1, x.y() + 1, x.w() - 2, x.h() - 2);
            if (arm) Gfx.block(c, box, UiTheme.ERROR);
            else if (overX) Gfx.block(c, box, UiTheme.BUTTON_HOVER);
            Gfx.cross(c, box, arm || overX ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY);
        }
        if (rows.size() > visibleRows) {
            int trackY = popup.y() + 1 + HEAD_ROWS * rowH, trackH = visibleRows * rowH;
            int thumbH = Math.max(6, trackH * visibleRows / rows.size());
            int maxScroll = rows.size() - visibleRows;
            int thumbY = trackY + (trackH - thumbH) * scroll / Math.max(1, maxScroll);
            c.fill(popup.right() - 4, trackY, popup.right() - 1, trackY + trackH, UiTheme.WELL);
            c.fill(popup.right() - 4, thumbY, popup.right() - 1, thumbY + thumbH, UiTheme.SCROLLBAR);
        }
    }
}
