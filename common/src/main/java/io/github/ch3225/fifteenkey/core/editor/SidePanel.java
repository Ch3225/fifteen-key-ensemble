package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.ArrayList;
import java.util.List;

/**
 * 左侧栏："声部"（列表、上移/下移/删除、添加）、"当前声部"（名称、乐器、谱表）、"乐谱"（标题、调号、拍号、速度）。
 * 行高随窗口高度变化；声部太多时列表可滚动。
 */
final class SidePanel {
    static final int PAD = 3;
    static final int MIN_ROW = 11;
    /** 调号下拉的 15 项：fifths −7..7 的大调名翻译键后缀。 */
    static final String[] KEY_SUFFIX = {"m7", "m6", "m5", "m4", "m3", "m2", "m1", "0", "p1", "p2", "p3", "p4", "p5",
            "p6", "p7"};
    static final int[] DENOMINATORS = {2, 4, 8, 16};

    private final ScoreEditorUi ui;
    UiRect rect = UiRect.EMPTY;
    int rowH = 14;
    private int hdrH = 11;

    // 声部列表
    UiRect listRect = UiRect.EMPTY;
    int listScroll;
    private int listRows;
    private int lastSeenPart = -1;
    final Button up, down, del, add;
    long deleteArmedUntil = Long.MIN_VALUE;
    int deleteArmedPart = -1;

    // 当前声部
    final TextField nameField;
    final Button instrument, staffTreble, staffBass, staffGrand;
    /** 上一次算“高音 / 低音能不能点”时的声部和结果（声部是不可变的，没换就不用重算）。 */
    private Part blockPart;
    private String blockTreble, blockBass;
    // 乐谱
    final TextField titleField, tempoField;
    final Button key, numMinus, numPlus, den, tempoMinus, tempoPlus, pickMinus, pickPlus;
    UiRect numCell = UiRect.EMPTY;
    UiRect pickCell = UiRect.EMPTY;

    private final List<UiRect> headers = new ArrayList<>();
    private final List<String> headerText = new ArrayList<>();
    private final List<UiRect> labelRects = new ArrayList<>();
    private final List<String> labelText = new ArrayList<>();

    SidePanel(ScoreEditorUi ui) {
        this.ui = ui;
        up = new Button(() -> ui.movePart(-1));
        up.icon = (c, a, col) -> Gfx.arrowUpDown(c, a, true, col);
        up.flat = true;
        down = new Button(() -> ui.movePart(1));
        down.icon = (c, a, col) -> Gfx.arrowUpDown(c, a, false, col);
        down.flat = true;
        del = new Button(this::deleteClicked);
        del.icon = (c, a, col) -> Gfx.cross(c, a, col);
        del.flat = true;
        add = new Button(ui::addPart);
        nameField = new TextField(32, ch -> true, ui::renamePart);
        titleField = new TextField(64, ch -> true, ui::setTitle);
        tempoField = new TextField(3, ch -> ch >= '0' && ch <= '9', ui::setTempoText);
        instrument = new Button(ui::openInstrumentDropdown);
        key = new Button(ui::openKeyDropdown);
        staffTreble = new Button(() -> ui.setStaffType(StaffType.SINGLE_TREBLE));
        staffBass = new Button(() -> ui.setStaffType(StaffType.SINGLE_BASS));
        staffGrand = new Button(() -> ui.setStaffType(StaffType.GRAND));
        numMinus = new Button(() -> ui.changeNumerator(-1));
        numMinus.label = "−";
        numPlus = new Button(() -> ui.changeNumerator(1));
        numPlus.label = "+";
        den = new Button(ui::cycleDenominator);
        tempoMinus = new Button(() -> ui.changeTempo(-4));
        tempoMinus.label = "−";
        tempoPlus = new Button(() -> ui.changeTempo(4));
        tempoPlus.label = "+";
        pickMinus = new Button(() -> ui.changePickup(-1));
        pickMinus.label = "−";
        pickPlus = new Button(() -> ui.changePickup(1));
        pickPlus.label = "+";
    }

    private void deleteClicked() {
        long now = ui.now();
        if (deleteArmedPart == ui.part && now - deleteArmedUntil < 0) {
            deleteArmedPart = -1;
            ui.deletePart();
        } else {
            deleteArmedPart = ui.part;
            deleteArmedUntil = now + 3_000_000_000L;
            ui.status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.ui.part.delete_confirm", "", now,
                    3_000_000_000L);
        }
    }

    boolean deleteArmed() {
        return deleteArmedPart == ui.part && ui.now() - deleteArmedUntil < 0;
    }

    List<Button> buttons() {
        return List.of(up, down, del, add, instrument, staffTreble, staffBass, staffGrand, key, numMinus, numPlus, den,
                pickMinus, pickPlus, tempoMinus, tempoPlus);
    }

    List<TextField> fields() {
        return List.of(nameField, titleField, tempoField);
    }

    // ------------------------------------------------------------------ 布局

    void layout(ScoreCanvas c, UiRect area, int preferredRow) {
        rect = area;
        headers.clear();
        headerText.clear();
        labelRects.clear();
        labelText.clear();
        Score s = ui.session.score();
        int n = s.parts().size();
        // 行高：在放得下"列表至少 2 行"的前提下尽量用首选行高
        int row = preferredRow;
        while (row > MIN_ROW && fixedHeight(row) + Math.min(2, n) * row > area.h() - 2 * PAD) row--;
        rowH = row;
        hdrH = Math.max(10, row - 2);
        int x = area.x() + PAD, w = area.w() - 2 * PAD;
        int y = area.y() + PAD;

        y = header(x, y, w, "fifteen_key_ensemble.editor.ui.section.parts");
        int availRows = Math.max(1, (area.bottom() - PAD - y - fixedHeight(row) + hdrH + 1) / row);
        listRows = Math.max(Math.min(n, 1), Math.min(n, availRows));
        listRect = new UiRect(x, y, w, listRows * row);
        if (lastSeenPart != ui.part) {
            if (ui.part < listScroll) listScroll = ui.part;
            if (ui.part >= listScroll + listRows) listScroll = ui.part - listRows + 1;
            lastSeenPart = ui.part;
        }
        listScroll = Math.max(0, Math.min(n - listRows, listScroll));
        // 选中行的小按钮
        up.rect = down.rect = del.rect = UiRect.EMPTY;
        int selRow = ui.part - listScroll;
        if (selRow >= 0 && selRow < listRows) {
            int b = row - 2, by = y + selRow * row + 1;
            int bx = x + w - 1 - 3 * b;
            up.rect = new UiRect(bx, by, b, b);
            down.rect = new UiRect(bx + b, by, b, b);
            del.rect = new UiRect(bx + 2 * b, by, b, b);
        }
        up.enabled = ui.part > 0;
        down.enabled = ui.part < n - 1;
        boolean armed = deleteArmed();
        del.danger = armed;
        del.enabled = n > 1;
        up.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.part.up");
        down.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.part.down");
        del.tooltip = ui.tr(armed ? "fifteen_key_ensemble.editor.ui.part.delete_confirm" : "fifteen_key_ensemble.editor.ui.part.delete");
        y += listRect.h() + 1;
        add.rect = new UiRect(x, y, w, row);
        add.label = ui.tr("fifteen_key_ensemble.editor.ui.part.add");
        add.flat = true;
        y += row + 3;

        int labelW = labelWidth(c, w);
        int cx = x + labelW, cw = w - labelW;
        Part p = s.parts().get(ui.part);
        y = header(x, y, w, "fifteen_key_ensemble.editor.ui.section.part");
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.name");
        nameField.rect = new UiRect(cx, y, cw, row - 1);
        nameField.sync(p.name());
        nameField.placeholder = ui.tr("fifteen_key_ensemble.editor.ui.part.unnamed");
        y += row + 1;
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.instrument");
        instrument.rect = new UiRect(cx, y, cw, row - 1);
        instrument.label = ui.instrumentName(p.defaultInstrument());
        y += row + 1;
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.staff");
        int sw = cw / 3;
        staffTreble.rect = new UiRect(cx, y, sw - 1, row - 1);
        staffBass.rect = new UiRect(cx + sw, y, sw - 1, row - 1);
        staffGrand.rect = new UiRect(cx + 2 * sw, y, cw - 2 * sw, row - 1);
        staffTreble.label = ui.tr("fifteen_key_ensemble.editor.ui.staff.treble");
        staffBass.label = ui.tr("fifteen_key_ensemble.editor.ui.staff.bass");
        staffGrand.label = ui.tr("fifteen_key_ensemble.editor.ui.staff.grand");
        staffTreble.selected = p.staffType() == StaffType.SINGLE_TREBLE;
        staffBass.selected = p.staffType() == StaffType.SINGLE_BASS;
        staffGrand.selected = p.staffType() == StaffType.GRAND;
        // “低音”只有声部里中央 C 以下的音不比以上的少时能点（决策 #51）；不能点时变灰，悬停说明原因。“高音”“两行”随时能点
        if (p != blockPart) {
            blockPart = p;
            blockTreble = ScoreQuery.staffTypeBlock(p, StaffType.SINGLE_TREBLE);
            blockBass = ScoreQuery.staffTypeBlock(p, StaffType.SINGLE_BASS);
        }
        staffTreble.enabled = blockTreble == null;
        staffTreble.tooltip = blockTreble == null ? null : ui.tr(blockTreble);
        staffBass.enabled = blockBass == null;
        staffBass.tooltip = blockBass == null ? null : ui.tr(blockBass);
        y += row + 3;

        y = header(x, y, w, "fifteen_key_ensemble.editor.ui.section.score");
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.title");
        titleField.rect = new UiRect(cx, y, cw, row - 1);
        titleField.sync(s.meta().title());
        titleField.placeholder = ui.tr("fifteen_key_ensemble.editor.ui.untitled");
        y += row + 1;
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.key");
        key.rect = new UiRect(cx, y, cw, row - 1);
        key.label = keyLabel(ui, s.keySigs().fifthsAt(0));
        y += row + 1;
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.time");
        TimeSigMap.Change ts = s.timeSigs().changeAtMeasure(0);
        int sq = row - 1;
        int numW = Math.max(c.textWidth("12") + 4, 10);
        numMinus.rect = new UiRect(cx, y, sq, sq);
        numCell = new UiRect(cx + sq, y, numW, sq);
        numPlus.rect = new UiRect(numCell.right(), y, sq, sq);
        int dx = numPlus.rect.right() + 2;
        den.rect = new UiRect(dx, y, Math.max(0, Math.min(c.textWidth("/16") + 8, cx + cw - dx)), sq);
        den.label = "/" + ts.den();
        numMinus.enabled = ts.num() > 1;
        numPlus.enabled = ts.num() < 12;
        y += row + 1;
        // 弱起小节：− 数值 +（单位 = 拍号分母时值；0 = 没有）
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.pickup");
        pickMinus.rect = new UiRect(cx, y, sq, sq);
        pickPlus.rect = new UiRect(cx + cw - sq, y, sq, sq);
        pickCell = new UiRect(cx + sq + 1, y, Math.max(0, cw - 2 * sq - 2), sq);
        int pstep = ScoreEditorUi.pickupStep(ts);
        pickMinus.enabled = s.pickupTicks() > 0;
        pickPlus.enabled = s.pickupTicks() + pstep < ts.measureTicks();
        pickMinus.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.pickup.tooltip");
        pickPlus.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.pickup.tooltip");
        y += row + 1;
        label(x, y, labelW, "fifteen_key_ensemble.editor.ui.label.tempo");
        tempoMinus.rect = new UiRect(cx, y, sq, sq);
        tempoPlus.rect = new UiRect(cx + cw - sq, y, sq, sq);
        tempoField.rect = new UiRect(cx + sq + 1, y, Math.max(0, cw - 2 * sq - 2), sq);
        int bpm = Math.round(s.tempo().initialBpm100() / 100f);
        tempoField.sync(Integer.toString(bpm));
        tempoMinus.enabled = bpm > 20;
        tempoPlus.enabled = bpm < 300;
        tempoMinus.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.label.tempo") + " −4";
        tempoPlus.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.label.tempo") + " +4";
    }

    /** 列表以外各部分的总高度（不含列表本身，含第一个标题）。 */
    private int fixedHeight(int row) {
        int hdr = Math.max(10, row - 2);
        return 3 * (hdr + 1) + (row + 3) + 3 * (row + 1) + 3 + 5 * (row + 1) + 1;
    }

    private int header(int x, int y, int w, String key) {
        headers.add(new UiRect(x, y, w, hdrH));
        headerText.add(ui.tr(key));
        return y + hdrH + 1;
    }

    private void label(int x, int y, int w, String key) {
        labelRects.add(new UiRect(x, y, w, rowH - 1));
        labelText.add(ui.tr(key));
    }

    private int labelWidth(ScoreCanvas c, int w) {
        String[] keys = {"name", "instrument", "staff", "title", "key", "time", "pickup", "tempo"};
        int max = 0;
        for (String k : keys) max = Math.max(max, c.textWidth(ui.tr("fifteen_key_ensemble.editor.ui.label." + k)));
        return Math.min(max + 5, (int) (w * 0.38f));
    }

    static String keyLabel(ScoreEditorUi ui, int fifths) {
        int f = Math.max(-7, Math.min(7, fifths));
        String count = f == 0 ? "0" : Math.abs(f) + (f > 0 ? "♯" : "♭");
        return ui.tr("fifteen_key_ensemble.editor.ui.key." + KEY_SUFFIX[f + 7]) + " (" + count + ")";
    }

    // ------------------------------------------------------------------ 绘制与输入

    /** 列表第 i 个可见行对应的矩形。 */
    UiRect partRow(int partIndex) {
        int r = partIndex - listScroll;
        if (r < 0 || r >= listRows) return UiRect.EMPTY;
        return new UiRect(listRect.x(), listRect.y() + r * rowH, listRect.w(), rowH);
    }

    void draw(ScoreCanvas c, int mx, int my, boolean caretOn) {
        Gfx.block(c, rect, UiTheme.PANEL);
        for (int i = 0; i < headers.size(); i++) {
            UiRect h = headers.get(i);
            int tw = Gfx.textLeft(c, headerText.get(i), h, 0, UiTheme.ACCENT);
            int ly = h.y() + h.h() / 2;
            if (h.x() + tw + 4 < h.right()) c.fill(h.x() + tw + 4, ly, h.right(), ly + 1, UiTheme.SEPARATOR);
        }
        for (int i = 0; i < labelRects.size(); i++) {
            Gfx.textLeft(c, labelText.get(i), labelRects.get(i), 0, UiTheme.TEXT_SECONDARY);
        }
        drawList(c, mx, my);
        add.draw(c, mx, my);
        for (TextField f : fields()) f.draw(c, mx, my, caretOn);
        drawDropdownButton(c, instrument, mx, my);
        drawDropdownButton(c, key, mx, my);
        for (Button b : List.of(staffTreble, staffBass, staffGrand, numMinus, numPlus, den, pickMinus, pickPlus,
                tempoMinus, tempoPlus)) {
            b.draw(c, mx, my);
        }
        Score s = ui.session.score();
        Gfx.textCenter(c, Integer.toString(s.timeSigs().changeAtMeasure(0).num()), numCell, UiTheme.TEXT);
        Gfx.textCenter(c, pickupText(s), pickCell, s.pickupTicks() > 0 ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY);
    }

    /** 弱起长度的显示：没有 = “无”，否则写成全音符的分数（1/4、1/8、3/8 …，与预置乐谱的 pickup 写法一致）。 */
    String pickupText(Score s) {
        int p = s.pickupTicks();
        if (p <= 0) return ui.tr("fifteen_key_ensemble.editor.ui.pickup.none");
        int whole = 4 * Score.PPQ;
        int a = p, b = whole;
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return (p / a) + "/" + (whole / a);
    }

    private void drawDropdownButton(ScoreCanvas c, Button b, int mx, int my) {
        UiRect r = b.rect;
        if (r.isEmpty()) return;
        boolean open = ui.dropdownAnchor() == b;
        Gfx.block(c, r, UiTheme.WELL);
        if (open) Gfx.outline(c, r, UiTheme.ACCENT);
        else if (r.contains(mx, my)) Gfx.outline(c, r, UiTheme.BUTTON_HOVER);
        int caretW = 7;
        Gfx.textLeft(c, b.label, new UiRect(r.x(), r.y(), r.w() - caretW, r.h()), 3, UiTheme.TEXT);
        Gfx.caret(c, r.right() - 5, r.y() + r.h() / 2f, 5, UiTheme.TEXT_SECONDARY);
    }

    private void drawList(ScoreCanvas c, int mx, int my) {
        Score s = ui.session.score();
        c.fill(listRect.x(), listRect.y(), listRect.right(), listRect.bottom(), UiTheme.WELL);
        int n = s.parts().size();
        for (int i = listScroll; i < Math.min(n, listScroll + listRows); i++) {
            UiRect r = partRow(i);
            boolean sel = i == ui.part;
            if (sel) {
                c.fill(r.x(), r.y(), r.right(), r.bottom(), UiTheme.ROW_SELECTED);
                c.fill(r.x(), r.y(), r.x() + 2, r.bottom(), UiTheme.ACCENT);
            } else if (r.contains(mx, my)) {
                c.fill(r.x(), r.y(), r.right(), r.bottom(), UiTheme.ROW_HOVER);
            }
            Part p = s.parts().get(i);
            String num = (i + 1) + ".";
            int numW = c.textWidth("99.") + 1;
            int ty = r.y() + UiTheme.textDy(r.h());
            c.text(num, r.x() + 4 + numW - c.textWidth(num), ty, sel ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY);
            int left = r.x() + 4 + numW + 3;
            int right = (sel && !up.rect.isEmpty() ? up.rect.x() : r.right()) - 3;
            int avail = right - left;
            String name = p.name().isEmpty() ? ui.tr("fifteen_key_ensemble.editor.ui.part.unnamed") : p.name();
            String inst = ui.instrumentName(p.defaultInstrument());
            int nameW = Math.min(c.textWidth(name), avail);
            int instAvail = avail - nameW - 6;
            if (instAvail < 24) {
                nameW = Math.min(nameW, Math.max(avail * 6 / 10, avail - Math.max(24, c.textWidth(inst)) - 6));
                instAvail = avail - nameW - 6;
            }
            Gfx.textLeft(c, name, new UiRect(left, r.y(), Math.max(0, nameW), r.h()), 0,
                    p.name().isEmpty() ? UiTheme.TEXT_DISABLED : UiTheme.TEXT);
            if (instAvail >= 14) {
                Gfx.textRight(c, inst, new UiRect(right - instAvail, r.y(), instAvail, r.h()), 0, UiTheme.TEXT_SECONDARY);
            }
        }
        up.draw(c, mx, my);
        down.draw(c, mx, my);
        del.draw(c, mx, my);
        // 列表滚动条
        if (n > listRows) {
            int th = Math.max(4, listRect.h() * listRows / n);
            int ty = listRect.y() + (listRect.h() - th) * listScroll / Math.max(1, n - listRows);
            c.fill(listRect.right() - 2, ty, listRect.right(), ty + th, UiTheme.SCROLLBAR);
        }
    }

    boolean click(double mx, double my) {
        if (!rect.contains(mx, my)) return false;
        for (TextField f : fields()) {
            if (f.rect.contains(mx, my)) {
                ui.focusField(f);
                return true;
            }
        }
        for (Button b : buttons()) {
            if (b.click(mx, my)) return true;
        }
        if (listRect.contains(mx, my)) {
            int i = listScroll + (int) ((my - listRect.y()) / rowH);
            if (i >= 0 && i < ui.session.score().parts().size()) ui.selectPart(i);
            return true;
        }
        return true;
    }

    boolean scroll(double mx, double my, double delta) {
        if (!rect.contains(mx, my)) return false;
        if (listRect.contains(mx, my)) {
            listScroll -= (int) Math.signum(delta);
            int n = ui.session.score().parts().size();
            listScroll = Math.max(0, Math.min(n - listRows, listScroll));
        }
        return true;
    }

    String tooltipAt(double mx, double my) {
        for (Button b : List.of(up, down, del, tempoMinus, tempoPlus, pickMinus, pickPlus, staffTreble, staffBass)) {
            if (b.hit(mx, my) && b.tooltip != null) return b.tooltip;
        }
        return null;
    }

    /** 所有可见控件的矩形（测试用：检查不出界、不重叠）。 */
    List<UiRect> controlRects() {
        List<UiRect> out = new ArrayList<>();
        for (Button b : buttons()) if (!b.rect.isEmpty()) out.add(b.rect);
        for (TextField f : fields()) out.add(f.rect);
        out.add(numCell);
        out.add(pickCell);
        out.add(listRect);
        out.addAll(labelRects);
        out.addAll(headers);
        return out;
    }
}
