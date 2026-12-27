package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.notate.Accidental;

import java.util.ArrayList;
import java.util.List;

/**
 * 上方工具栏：最左边是模式三段开关（浏览 / 选择 / 插入，当前模式用强调色），然后是时值（全音符~三十二分，键 7~2）、
 * 附点、三连音、休止、♯ ♭ ♮（只对下一个音）、撤销、重做。浏览模式下除模式开关外都不可用。
 * 放不下时依次：藏按键提示 → 模式开关换短名 → 缩小按钮。
 */
final class Toolbar {
    static final Glyph[] DURATION_GLYPHS = {Glyph.NOTE_WHOLE, Glyph.NOTE_HALF_UP, Glyph.NOTE_QUARTER_UP,
            Glyph.NOTE_8TH_UP, Glyph.NOTE_16TH_UP, Glyph.NOTE_32ND_UP};
    static final int MIN_BUTTON = 10;
    static final int GAP = 2;
    /** 模式开关几段之间的空隙（连成一组）。 */
    static final int SEGMENT_GAP = 1;
    static final int GROUP_GAP = 7;
    /** 模式按钮文字左右的留白。 */
    static final int LABEL_PAD = 8;

    private final ScoreEditorUi ui;
    UiRect rect = UiRect.EMPTY;
    final Button[] modes = new Button[EditorMode.values().length];
    final Button[] durations = new Button[6];
    final Button dot, triplet, rest, sharp, flat, natural, undo, redo;
    /** 各组（组间留较大空隙并画分隔线）。第 0 组是模式开关。 */
    private final List<List<Button>> groups = new ArrayList<>();
    private final List<Integer> separators = new ArrayList<>();
    /** 模式开关当前用的是不是短名。 */
    boolean shortModeLabels;

    Toolbar(ScoreEditorUi ui) {
        this.ui = ui;
        List<Button> g0 = new ArrayList<>();
        for (EditorMode m : EditorMode.values()) {
            Button b = new Button(() -> ui.setMode(m));
            modes[m.ordinal()] = b;
            g0.add(b);
        }
        List<Button> g1 = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            final int type = t;
            Button b = new Button(() -> ui.durationButton(type));
            Glyph gl = DURATION_GLYPHS[t];
            b.icon = (c, a, col) -> Gfx.glyphCentered(c, gl, a.inset(1), (a.h() - 2) / 5.0f, col);
            b.hint = Integer.toString(7 - t);
            durations[t] = b;
            g1.add(b);
        }
        dot = new Button(ui::toggleDot);
        dot.icon = (c, a, col) -> Gfx.glyphCentered(c, Glyph.AUGMENTATION_DOT, a, a.h() / 3.2f, col);
        dot.hint = ".";
        triplet = new Button(ui::toggleTriplet);
        triplet.icon = (c, a, col) -> Gfx.glyphCentered(c, Glyph.TUPLET_3, a, a.h() / 2.2f, col);
        triplet.hint = "T";
        rest = new Button(ui::toggleRest);
        rest.icon = (c, a, col) -> Gfx.glyphCentered(c, Glyph.REST_QUARTER, a.inset(1), (a.h() - 2) / 3.4f, col);
        rest.hint = "0";
        sharp = accButton(Accidental.SHARP, Glyph.ACCIDENTAL_SHARP);
        flat = accButton(Accidental.FLAT, Glyph.ACCIDENTAL_FLAT);
        natural = accButton(Accidental.NATURAL, Glyph.ACCIDENTAL_NATURAL);
        undo = new Button(ui::undo);
        undo.icon = (c, a, col) -> Gfx.undoArrow(c, a, false, col);
        redo = new Button(ui::redo);
        redo.icon = (c, a, col) -> Gfx.undoArrow(c, a, true, col);
        groups.add(g0);
        groups.add(g1);
        groups.add(List.of(dot, triplet, rest));
        groups.add(List.of(sharp, flat, natural));
        groups.add(List.of(undo, redo));
    }

    private Button accButton(Accidental acc, Glyph g) {
        Button b = new Button(() -> ui.toggleAccidental(acc));
        b.icon = (c, a, col) -> Gfx.glyphCentered(c, g, a.inset(1), (a.h() - 2) / 3.4f, col);
        return b;
    }

    Button modeButton(EditorMode m) {
        return modes[m.ordinal()];
    }

    /** 布局（每帧，需要画布量文字与翻译）。 */
    void layout(ScoreCanvas c, UiRect area) {
        rect = area;
        boolean edit = ui.editingEnabled();
        for (EditorMode m : EditorMode.values()) {
            Button b = modes[m.ordinal()];
            b.selected = ui.mode == m;
            b.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.mode." + m.id) + " (" + m.keyLetter + ")";
        }
        String[] names = {"whole", "half", "quarter", "eighth", "sixteenth", "thirty_second"};
        for (int t = 0; t < 6; t++) {
            durations[t].tooltip = ui.tr("fifteen_key_ensemble.editor.ui.dur." + names[t]) + " (" + (7 - t) + ")";
            durations[t].selected = edit && ui.durType == t;
            durations[t].enabled = edit;
        }
        dot.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.dot") + " (.)";
        dot.selected = edit && ui.dotted;
        triplet.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.triplet") + " (T)";
        triplet.selected = ui.triplet;
        triplet.enabled = ui.canTriplet();
        rest.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.rest") + " (0)";
        rest.selected = edit && ui.restMode;
        sharp.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.sharp");
        flat.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.flat");
        natural.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.natural");
        sharp.selected = edit && ui.armed == Accidental.SHARP;
        flat.selected = edit && ui.armed == Accidental.FLAT;
        natural.selected = edit && ui.armed == Accidental.NATURAL;
        for (Button b : List.of(dot, rest, sharp, flat, natural)) b.enabled = edit;
        undo.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.undo") + " (Ctrl+Z)";
        redo.tooltip = ui.tr("fifteen_key_ensemble.editor.ui.tool.redo") + " (Ctrl+Y)";
        undo.enabled = edit && ui.session.canUndo();
        redo.enabled = edit && ui.session.canRedo();

        int avail = area.w() - 2 * GAP;
        int bh = Math.max(MIN_BUTTON, area.h() - 4);
        boolean hints = true, shortLabels = false;
        while (true) {
            setModeLabels(shortLabels);
            int total = totalWidth(c, bh, hints);
            if (total <= avail) break;
            if (hints) hints = false;
            else if (!shortLabels) shortLabels = true;
            else if (bh > MIN_BUTTON) bh--;
            else break;
        }
        shortModeLabels = shortLabels;
        int gap = totalWidth(c, bh, hints) <= avail ? GAP : 1;
        int x = area.x() + GAP;
        int y = area.y() + (area.h() - bh) / 2;
        separators.clear();
        for (int gi = 0; gi < groups.size(); gi++) {
            if (gi > 0) {
                separators.add(x + GROUP_GAP / 2 - gap);
                x += GROUP_GAP - gap;
            }
            int inner = gi == 0 ? SEGMENT_GAP : gap;
            List<Button> g = groups.get(gi);
            for (int i = 0; i < g.size(); i++) {
                Button b = g.get(i);
                b.showHint = hints;
                int w = buttonWidth(c, b, bh, hints);
                b.rect = new UiRect(x, y, Math.min(w, Math.max(0, area.right() - x)), bh);
                x += w + (i + 1 < g.size() ? inner : gap);
            }
        }
    }

    private void setModeLabels(boolean shortLabels) {
        for (EditorMode m : EditorMode.values()) {
            modes[m.ordinal()].label = ui.tr("fifteen_key_ensemble.editor.ui.mode." + m.id + (shortLabels ? "_short" : ""));
        }
    }

    private int totalWidth(ScoreCanvas c, int bh, boolean hints) {
        int total = 0;
        for (int gi = 0; gi < groups.size(); gi++) {
            List<Button> g = groups.get(gi);
            for (Button b : g) total += buttonWidth(c, b, bh, hints);
            total += (g.size() - 1) * (gi == 0 ? SEGMENT_GAP : GAP);
        }
        return total + (groups.size() - 1) * GROUP_GAP;
    }

    private static int buttonWidth(ScoreCanvas c, Button b, int bh, boolean hints) {
        if (b.icon == null && b.label != null) return Math.max(bh, c.textWidth(b.label) + LABEL_PAD);
        return hints && b.hint != null ? bh + c.textWidth(b.hint) + 3 : bh;
    }

    void draw(ScoreCanvas c, int mx, int my) {
        Gfx.block(c, rect, UiTheme.PANEL);
        for (int sx : separators) {
            c.fill(sx, rect.y() + 4, sx + 1, rect.bottom() - 4, UiTheme.SEPARATOR);
        }
        for (Button b : all()) b.draw(c, mx, my);
    }

    List<Button> all() {
        List<Button> out = new ArrayList<>();
        for (List<Button> g : groups) out.addAll(g);
        return out;
    }

    boolean click(double mx, double my) {
        if (!rect.contains(mx, my)) return false;
        for (Button b : all()) {
            if (b.click(mx, my)) return true;
        }
        return true;
    }

    String tooltipAt(double mx, double my) {
        for (Button b : all()) {
            if (b.hit(mx, my)) return b.tooltip;
        }
        return null;
    }
}
