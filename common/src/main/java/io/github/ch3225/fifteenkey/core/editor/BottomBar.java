package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

import java.util.List;

/**
 * 下方栏：播放 / 暂停 / 停止 / 循环（整首）四个按钮、播放位置（"第 3 小节 第 2 拍"，与谱面上的标记同色）、状态行（平时是当前模式的操作提示，
 * 有消息时显示几秒）、未保存标记、“曲库”和“署名”（外壳知道曲库时才有，决策 #47）、保存按钮。
 */
final class BottomBar {
    /** 播放控制按钮之间的空隙。 */
    static final int TRANSPORT_GAP = 2;

    private final ScoreEditorUi ui;
    UiRect rect = UiRect.EMPTY;
    final Button play, pause, stop, loop, save, sign, library;
    /** “署名”会不会先弹出“更新 / 另出一版”（按钮右边画一个小三角）。 */
    private boolean signMenu;
    UiRect positionRect = UiRect.EMPTY;
    UiRect statusRect = UiRect.EMPTY;
    UiRect dirtyRect = UiRect.EMPTY;
    private String dirtyText = "";
    String positionText = "";

    BottomBar(ScoreEditorUi ui) {
        this.ui = ui;
        play = new Button(ui::startPlayback);
        play.icon = Gfx::play;
        pause = new Button(ui::pausePlayback);
        pause.icon = Gfx::pause;
        stop = new Button(ui::stopPlayback);
        stop.icon = Gfx::stop;
        loop = new Button(ui::toggleLoop);
        loop.icon = Gfx::loop;
        save = new Button(ui::requestSave);
        sign = new Button(ui::signClicked);
        library = new Button(ui::toggleLibrary);
    }

    /** 播放控制的四个按钮（从左到右）。 */
    List<Button> transport() {
        return List.of(play, pause, stop, loop);
    }

    void layout(ScoreCanvas c, UiRect area) {
        rect = area;
        int bh = Math.max(10, area.h() - 4);
        int y = area.y() + (area.h() - bh) / 2;
        int x = area.x() + 2;
        int bw = bh + 4;
        boolean playing = ui.playback.playing(), paused = ui.playback.paused();
        play.rect = new UiRect(x, y, bw, bh);
        pause.rect = new UiRect(play.rect.right() + TRANSPORT_GAP, y, bw, bh);
        stop.rect = new UiRect(pause.rect.right() + TRANSPORT_GAP, y, bw, bh);
        loop.rect = new UiRect(stop.rect.right() + TRANSPORT_GAP, y, bw, bh);
        // 播放键：正在播放时亮着（再点没有意义，所以不可用）；暂停时是“继续”
        play.selected = playing;
        play.enabled = !playing;
        pause.selected = paused;
        pause.enabled = playing;
        stop.enabled = playing || paused;
        loop.selected = ui.playback.loop();
        String space = " (" + ui.tr("fifteen_key_ensemble.editor.ui.key_space") + ")";
        play.tooltip = ui.tr(paused ? "fifteen_key_ensemble.editor.ui.tool.resume" : "fifteen_key_ensemble.editor.ui.tool.play") + space;
        pause.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.pause");
        stop.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.stop") + (playing ? space : "");
        loop.tooltip = ui.tr(ui.playback.loop() ? "fifteen_key_ensemble.editor.ui.tool.loop_on" : "fifteen_key_ensemble.editor.ui.tool.loop_off");
        save.label = ui.tr("fifteen_key_ensemble.editor.save");
        save.tooltip = ui.tr("fifteen_key_ensemble.editor.save") + " (Ctrl+S)";
        int sw = Math.min(c.textWidth(save.label) + 12, Math.max(24, area.w() / 4));
        save.rect = new UiRect(area.right() - 2 - sw, y, sw, bh);
        save.enabled = !ui.savePending;
        int left = layoutLibrary(c, y, bh, save.rect.x());
        dirtyText = ui.session.isDirty() ? "● " + ui.tr("fifteen_key_ensemble.editor.ui.unsaved") : "";
        int dw = dirtyText.isEmpty() ? 0 : Math.min(c.textWidth(dirtyText) + 4, Math.max(0, area.w() / 5));
        dirtyRect = new UiRect(left - 4 - dw, area.y(), dw, area.h());
        positionText = ui.positionText();
        int px = loop.rect.right() + 6;
        int pw = Math.min(c.textWidth(positionText) + 2, Math.max(0, area.w() / 4));
        positionRect = new UiRect(px, area.y(), pw, area.h());
        int sx = positionRect.right() + 8;
        statusRect = new UiRect(sx, area.y(), Math.max(0, dirtyRect.x() - 4 - sx), area.h());
    }

    /**
     * “曲库 n/20”和“署名”，排在“保存”左边；外壳不知道曲库时两个都不显示。
     *
     * @param right “保存”按钮的左边界
     * @return 这一组最左边的 x（没有这一组时就是 right）
     */
    private int layoutLibrary(ScoreCanvas c, int y, int bh, int right) {
        LibraryView v = ui.library();
        if (!v.known()) {
            sign.rect = UiRect.EMPTY;
            library.rect = UiRect.EMPTY;
            return right;
        }
        // 署名：手里是署了名的总谱、又没改过时没有可署的（显示“已署名”）；能更新时先弹出两个选择
        boolean done = ui.signedUnchanged();
        signMenu = !done && v.update() != null;
        sign.label = ui.tr(done ? "fifteen_key_ensemble.editor.sign.done" : "fifteen_key_ensemble.editor.sign");
        sign.enabled = !done && !ui.savePending;
        sign.selected = ui.dropdownAnchor() == sign;
        sign.tooltip = done
                ? ui.tr("fifteen_key_ensemble.editor.sign.done.tooltip").replace("{0}", v.signer())
                : ui.tr(signMenu ? "fifteen_key_ensemble.editor.sign.tooltip_menu" : "fifteen_key_ensemble.editor.sign.tooltip");
        sign.labelPadRight = signMenu ? MENU_MARK : 0;
        int sw = c.textWidth(sign.label) + 12 + sign.labelPadRight;
        sign.rect = new UiRect(right - 2 - sw, y, sw, bh);
        library.label = ui.tr("fifteen_key_ensemble.editor.library") + " " + v.pieces().size() + "/" + v.slots();
        library.selected = ui.libraryOpen();
        library.tooltip = ui.tr("fifteen_key_ensemble.editor.library.tooltip");
        library.labelPadRight = MENU_MARK;
        int lw = c.textWidth(library.label) + 12 + MENU_MARK;
        library.rect = new UiRect(sign.rect.x() - 2 - lw, y, lw, bh);
        return library.rect.x();
    }

    /** 会弹出列表的按钮右边那个小三角占的宽度。 */
    private static final int MENU_MARK = 7;

    private static void menuMark(ScoreCanvas c, Button b) {
        if (b.rect.isEmpty()) return;
        Gfx.caret(c, b.rect.right() - 6, b.rect.y() + b.rect.h() / 2f, 5,
                b.enabled ? UiTheme.TEXT_SECONDARY : UiTheme.TEXT_DISABLED);
    }

    void draw(ScoreCanvas c, int mx, int my, String status, int statusColor) {
        Gfx.block(c, rect, UiTheme.PANEL);
        for (Button b : transport()) b.draw(c, mx, my);
        save.draw(c, mx, my);
        sign.draw(c, mx, my);
        library.draw(c, mx, my);
        if (signMenu) menuMark(c, sign);
        menuMark(c, library);
        Gfx.textLeft(c, positionText, positionRect, 0, UiTheme.MARKER_TEXT);
        if (status != null) Gfx.textLeft(c, status, statusRect, 0, statusColor);
        if (!dirtyText.isEmpty()) Gfx.textRight(c, dirtyText, dirtyRect, 0, UiTheme.WARN);
    }

    boolean click(double mx, double my) {
        if (!rect.contains(mx, my)) return false;
        for (Button b : transport()) {
            if (b.click(mx, my)) return true;
        }
        if (sign.click(mx, my) || library.click(mx, my)) return true;
        save.click(mx, my);
        return true;
    }

    String tooltipAt(double mx, double my) {
        for (Button b : transport()) {
            if (b.hit(mx, my)) return b.tooltip;
        }
        if (save.hit(mx, my)) return save.tooltip;
        if (sign.hit(mx, my)) return sign.tooltip;
        if (library.hit(mx, my)) return library.tooltip;
        return null;
    }
}
