package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.NoteRef;
import io.github.ch3225.fifteenkey.core.edit.ScoreOps;
import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.Q;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.W;
import static org.junit.jupiter.api.Assertions.*;

/** 用假宿主、假时钟、量字画布像外壳一样驱动编辑器界面，检查得到的乐谱与发出的调用。 */
class ScoreEditorUiTest {
    /** 一个测试场景。 */
    static final class Driver {
        final UiFixtures.FakeHost host = new UiFixtures.FakeHost();
        final UiFixtures.FakeClock clock = new UiFixtures.FakeClock();
        final ScoreEditorUi ui;
        UiFixtures.MeasuringCanvas canvas;

        Driver(Score s) {
            this(s, 640, 360);
        }

        Driver(Score s, int w, int h) {
            ui = new ScoreEditorUi(s, host, clock);
            resize(w, h, 1f);
        }

        void resize(int w, int h, float widen) {
            canvas = new UiFixtures.MeasuringCanvas(w, h, widen);
            ui.resize(w, h);
            frame();
        }

        void frame() {
            ui.render(canvas, -1, -1);
        }

        void click(float x, float y) {
            ui.mouseClicked(x, y, 0);
            ui.mouseReleased(x, y, 0);
            frame();
        }

        void click(UiRect r) {
            assertFalse(r.isEmpty(), "控件不可见");
            click(r.x() + r.w() / 2f, r.y() + r.h() / 2f);
        }

        void rightClick(float x, float y) {
            ui.mouseClicked(x, y, 1);
            ui.mouseReleased(x, y, 1);
            frame();
        }

        /** 按下并松开一个键（松开时修饰键也已松开，和真人按完组合键一样）。 */
        boolean key(int k, int mods) {
            boolean r = ui.keyPressed(k, 0, mods);
            ui.keyReleased(k, 0, 0);
            frame();
            return r;
        }

        boolean key(int k) {
            return key(k, 0);
        }

        void type(String s) {
            for (char ch : s.toCharArray()) ui.charTyped(ch, 0);
        }

        /** 点谱表上 tick 处的某个位置。 */
        void clickStaff(int tick, int staff, int pos) {
            float[] p = ui.paper.pointFor(tick, staff, pos);
            click(p[0] + 1, p[1]);
        }

        float[] head(int voice, int tick, int midi) {
            float[] p = ui.paper.headCenter(new NoteRef(ui.part, voice, tick, midi));
            assertNotNull(p, "找不到符头");
            return p;
        }

        Score score() {
            return ui.session.score();
        }

        ChordEvent chordAt(int part, int voice, int tick) {
            Event e = ScoreQuery.eventStartingAt(score(), part, voice, tick);
            return e instanceof ChordEvent c ? c : null;
        }

        void advance(long ms) {
            clock.advanceMillis(ms);
            ui.tick();
        }

        /** 切换模式（与点工具栏的模式按钮相同）。 */
        Driver mode(EditorMode m) {
            click(ui.toolbar.modeButton(m).rect);
            assertEquals(m, ui.mode);
            return this;
        }

        /** 按住某个修饰键（GLFW 键码）点一下。 */
        void clickWith(int modifierKey, float x, float y) {
            int mods = modifierKey == Keys.LEFT_CONTROL ? Keys.MOD_CONTROL : Keys.MOD_SHIFT;
            ui.keyPressed(modifierKey, 0, mods);
            click(x, y);
            ui.keyReleased(modifierKey, 0, 0);
        }

        /** 左键从 (x0,y0) 拖到 (x1,y1)，中间经过几个点，然后松开。 */
        void drag(float x0, float y0, float x1, float y1) {
            ui.mouseClicked(x0, y0, 0);
            for (int i = 1; i <= 4; i++) {
                ui.mouseDragged(x0 + (x1 - x0) * i / 4f, y0 + (y1 - y0) * i / 4f, 0, 0, 0);
            }
            ui.mouseReleased(x1, y1, 0);
            frame();
        }

        /** 选择模式下点某个音的符头中心。 */
        void clickHead(int voice, int tick, int midi) {
            float[] p = head(voice, tick, midi);
            click(p[0], p[1]);
        }

        java.util.Set<NoteRef> sel() {
            return ui.selection;
        }
    }

    static List<Integer> midis(ChordEvent c) {
        return c.pitches().stream().map(NotePitch::midi).toList();
    }

    // ================================================================== 放音符

    @Test
    void clickPlacesNoteAndSounds() {
        Driver d = new Driver(EditorDefaults.blankScore());
        assertEquals(EditorMode.INSERT, d.ui.mode, "空白乐谱打开时是插入模式");
        d.clickStaff(0, 0, 2); // G4
        ChordEvent c = d.chordAt(0, 0, 0);
        assertNotNull(c);
        assertEquals(Q, c.duration());
        assertEquals(List.of(67), midis(c));
        assertEquals(new NoteRef(0, 0, 0, 67), d.ui.lastPlaced);
        assertTrue(d.sel().isEmpty(), "插入模式不选中");
        assertEquals(List.of("on 0 67 100"), d.host.calls);
        d.advance(200);
        assertFalse(d.host.calls.contains("off 0 67"));
        d.advance(150);
        assertTrue(d.host.calls.contains("off 0 67"));
    }

    @Test
    void secondBeatOfEmptyMeasureAndThirdBeat() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(W + 2 * Q, 0, 4); // 第 2 小节第 3 拍 B4
        ChordEvent c = d.chordAt(0, 0, W + 2 * Q);
        assertNotNull(c);
        assertEquals(List.of(71), midis(c));
        assertEquals(0, d.ui.playPos, "放音不移动播放位置");
    }

    @Test
    void keySignatureGivesSharpF() {
        Score g = ScoreOps.setKey(EditorDefaults.blankScore(), 1);
        Driver d = new Driver(g);
        d.clickStaff(0, 0, 1); // F 线（第一间）→ ♯F4
        assertEquals(List.of(66), midis(d.chordAt(0, 0, 0)));
    }

    @Test
    void armedAccidentalAppliesToNextNoteOnly() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.click(d.ui.toolbar.flat.rect);
        assertEquals(Accidental.FLAT, d.ui.armed);
        d.click(d.ui.toolbar.flat.rect);
        assertEquals(Accidental.NONE, d.ui.armed, "再点一次取消");
        d.click(d.ui.toolbar.flat.rect);
        d.clickStaff(0, 0, 4); // ♭B4
        ChordEvent c = d.chordAt(0, 0, 0);
        assertEquals(List.of(70), midis(c));
        assertEquals(new Spelling(6, -1), c.pitches().get(0).spelling());
        assertEquals(Accidental.NONE, d.ui.armed);
        d.clickStaff(Q, 0, 4);
        assertEquals(List.of(71), midis(d.chordAt(0, 0, Q)));
    }

    @Test
    void dottedEighthFromKeys() {
        Driver d = new Driver(EditorDefaults.blankScore());
        assertTrue(d.key(Keys.KEY_0 + 4));
        assertTrue(d.key(Keys.PERIOD));
        assertEquals(NotatedValue.EIGHTH, d.ui.durType);
        assertTrue(d.ui.dotted);
        d.clickStaff(0, 0, 3);
        assertEquals(360, d.chordAt(0, 0, 0).duration());
        assertEquals(List.of(69), midis(d.chordAt(0, 0, 0)));
    }

    @Test
    void digitKeysSelectDurations() {
        Driver d = new Driver(EditorDefaults.blankScore());
        int[] keys = {7, 6, 5, 4, 3, 2};
        for (int i = 0; i < 6; i++) {
            d.key(Keys.KEY_0 + keys[i]);
            assertEquals(i, d.ui.durType);
        }
        d.key(Keys.KEY_0);
        assertTrue(d.ui.restMode);
        d.key(Keys.KEY_0);
        assertFalse(d.ui.restMode);
        d.key(Keys.PERIOD);
        d.key(Keys.PERIOD);
        assertFalse(d.ui.dotted);
    }

    @Test
    void restModeClearsRange() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        d.key(Keys.KEY_0);
        d.key(Keys.KEY_0 + 6); // 二分休止
        d.clickStaff(0, 0, 4);
        assertNull(ScoreQuery.eventStartingAt(d.score(), 0, 0, 0));
        assertNull(ScoreQuery.eventStartingAt(d.score(), 0, 0, Q));
        assertNotNull(d.chordAt(0, 0, 2 * Q));
        assertTrue(d.sel().isEmpty());
        assertNull(d.ui.lastPlaced);
        assertTrue(d.host.ons().isEmpty(), "休止不发声");
    }

    @Test
    void chordBuildingAndOverwrite() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 2);
        d.clickStaff(0, 0, 4);
        d.clickStaff(0, 0, 6);
        assertEquals(List.of(67, 71, 74), midis(d.chordAt(0, 0, 0)));
        // 二分音符覆盖原来的四分和弦与后面的音
        d.clickStaff(Q, 0, 0);
        d.key(Keys.KEY_0 + 6);
        d.clickStaff(0, 0, 9); // G5（离已有符头足够远，不会点成选中）
        ChordEvent c = d.chordAt(0, 0, 0);
        assertEquals(960, c.duration());
        assertEquals(List.of(79), midis(c));
        assertNull(ScoreQuery.eventStartingAt(d.score(), 0, 0, Q));
    }

    @Test
    void grandStaffLowerStaffUsesBassClef() {
        Score s = ScoreOps.setStaffType(EditorDefaults.blankScore(), 0, StaffType.GRAND);
        Driver d = new Driver(s);
        d.clickStaff(0, 1, 4); // 低音谱表中线 D3
        int v = ScoreQuery.voiceOfStaff(d.score().parts().get(0), 1);
        assertTrue(v >= 0);
        assertEquals(List.of(50), midis(d.chordAt(0, v, 0)));
    }

    @Test
    void outOfInstrumentRangeStillPlacedWithWarning() {
        Score s = ScoreOps.setInstrument(EditorDefaults.blankScore(), 0, 3); // 长笛 60..96
        Driver d = new Driver(s);
        d.clickStaff(0, 0, -4); // A3
        assertEquals(List.of(57), midis(d.chordAt(0, 0, 0)));
        assertTrue(d.ui.status.active(d.clock.t));
        assertEquals(StatusLine.Level.WARN, d.ui.status.level());
    }

    // ================================================================== 选中、拖动、键盘

    @Test
    void dragMovesByStaffStepsAsOneUndoStep() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        float[] p = d.head(0, 2 * Q, 67);
        Score before = d.score();
        d.ui.mouseClicked(p[0], p[1], 0);
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 2 * Q, 67)), d.sel());
        float half = d.ui.paper.staffSpace() / 2f;
        d.ui.mouseDragged(p[0], p[1] - half, 0, 0, -half);
        d.ui.mouseDragged(p[0], p[1] - 2 * half, 0, 0, -half);
        d.frame();
        assertSame(before, d.score(), "拖动中只是预览");
        d.ui.mouseReleased(p[0], p[1] - 2 * half, 0);
        d.frame();
        assertEquals(List.of(71), midis(d.chordAt(0, 0, 2 * Q)));
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 2 * Q, 71)), d.sel());
        assertEquals(List.of("on 0 67 100", "on 0 69 100", "on 0 71 100"), d.host.ons());
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(before, d.score(), "一次撤销回到拖动前");
        assertFalse(d.ui.session.canUndo());
    }

    @Test
    void arrowKeysOctaveAndDelete() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        float[] p = d.head(0, 0, 60);
        d.click(p[0], p[1]);
        assertTrue(d.key(Keys.UP));
        assertEquals(List.of(61), midis(d.chordAt(0, 0, 0)));
        assertTrue(d.key(Keys.UP, Keys.MOD_CONTROL));
        assertEquals(List.of(73), midis(d.chordAt(0, 0, 0)));
        assertTrue(d.key(Keys.DOWN));
        assertTrue(d.key(Keys.DOWN, Keys.MOD_CONTROL));
        assertEquals(List.of(60), midis(d.chordAt(0, 0, 0)));
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 0, 60)), d.sel());
        assertTrue(d.key(Keys.DELETE));
        assertNull(ScoreQuery.eventStartingAt(d.score(), 0, 0, 0));
        assertTrue(d.sel().isEmpty());
        assertFalse(d.key(Keys.DELETE), "没有选中时不处理");
        assertFalse(d.key(Keys.UP));
    }

    @Test
    void wheelOnSelectedHeadChangesPitchElsewhereScrolls() {
        Driver d = new Driver(UiFixtures.longScore(40)).mode(EditorMode.SELECT);
        float[] p = d.head(0, 0, 60);
        d.click(p[0], p[1]);
        assertTrue(d.ui.mouseScrolled(p[0], p[1], 1));
        d.frame();
        assertEquals(List.of(61), midis(d.chordAt(0, 0, 0)));
        float s0 = d.ui.paper.scroll();
        UiRect r = d.ui.paper.rect;
        d.ui.mouseScrolled(r.right() - 10, r.bottom() - 10, -2);
        assertTrue(d.ui.paper.scroll() > s0);
    }

    @Test
    void rightClickDeletesAndEmptyClickClearsSelection() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        float[] p = d.head(0, Q, 60);
        d.click(p[0], p[1]);
        assertFalse(d.sel().isEmpty());
        UiRect r = d.ui.paper.rect;
        d.click(r.right() - 20, r.bottom() - 5); // 空白纸面
        assertTrue(d.sel().isEmpty());
        Score before = d.score();
        d.rightClick(p[0], p[1]);
        assertSame(before, d.score(), "选择模式下右键不删");
        d.mode(EditorMode.INSERT);
        d.rightClick(p[0], p[1]);
        assertNull(ScoreQuery.eventStartingAt(d.score(), 0, 0, Q));
        assertNotNull(d.chordAt(0, 0, 0));
    }

    @Test
    void undoRedoKeysAndButtons() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 2);
        Score one = d.score();
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertNull(d.chordAt(0, 0, 0));
        assertTrue(d.key(Keys.Y, Keys.MOD_CONTROL));
        assertEquals(one, d.score());
        d.click(d.ui.toolbar.undo.rect);
        assertNull(d.chordAt(0, 0, 0));
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL | Keys.MOD_SHIFT));
        assertEquals(one, d.score());
        d.click(d.ui.toolbar.undo.rect);
        d.click(d.ui.toolbar.redo.rect);
        assertEquals(one, d.score());
    }

    @Test
    void escapeOnlyFalseWhenNothingToDismiss() {
        Driver d = new Driver(UiFixtures.twinkle());
        assertFalse(d.key(Keys.ESCAPE));
        d.click(d.ui.side.instrument.rect);
        assertNotNull(d.ui.dropdown());
        assertTrue(d.key(Keys.ESCAPE));
        assertNull(d.ui.dropdown());
        d.click(d.ui.side.titleField.rect);
        d.type("xyz");
        assertTrue(d.key(Keys.ESCAPE));
        assertNull(d.ui.focusedField());
        assertEquals("小星星", d.score().meta().title(), "Esc 取消输入");
        d.mode(EditorMode.SELECT);
        float[] p = d.head(0, 0, 60);
        d.click(p[0], p[1]);
        assertTrue(d.key(Keys.ESCAPE));
        assertTrue(d.sel().isEmpty(), "先取消选中");
        assertEquals(EditorMode.SELECT, d.ui.mode);
        assertTrue(d.key(Keys.ESCAPE));
        assertEquals(EditorMode.VIEW, d.ui.mode, "再回到浏览");
        assertFalse(d.key(Keys.ESCAPE));
        d.mode(EditorMode.INSERT);
        assertTrue(d.key(Keys.ESCAPE));
        assertEquals(EditorMode.VIEW, d.ui.mode, "插入 → 浏览");
        assertFalse(d.key(Keys.ESCAPE));
    }

    @Test
    void textFieldSwallowsKeys() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.click(d.ui.side.nameField.rect);
        assertSame(d.ui.side.nameField, d.ui.focusedField());
        assertTrue(d.key(Keys.KEY_0 + 7));
        assertTrue(d.key(Keys.SPACE));
        assertTrue(d.key(Keys.BACKSPACE));
        assertTrue(d.key(Keys.BACKSPACE));
        d.type("主旋律 2");
        assertEquals(NotatedValue.QUARTER, d.ui.durType, "数字键进了输入框");
        assertFalse(d.ui.playback.playing());
        assertTrue(d.ui.charTyped('!', 0));
        assertTrue(d.key(Keys.ENTER));
        assertNull(d.ui.focusedField());
        assertEquals("主旋律 2!", d.score().parts().get(0).name());
        assertFalse(d.ui.charTyped('x', 0), "没有焦点时不处理字符");
    }

    @Test
    void clickingElsewhereCommitsField() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.click(d.ui.side.titleField.rect);
        d.key(Keys.END);
        d.type("!");
        UiRect r = d.ui.paper.rect;
        d.click(r.right() - 20, r.bottom() - 5);
        assertEquals("小星星!", d.score().meta().title());
    }

    // ================================================================== 声部

    @Test
    void addMoveRenameDeleteParts() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.click(d.ui.side.add.rect);
        assertEquals(2, d.score().parts().size());
        assertEquals(1, d.ui.part);
        assertEquals("", d.score().parts().get(1).name()); // 新声部不起名字
        assertEquals(0, d.score().parts().get(1).defaultInstrument());
        d.click(d.ui.side.up.rect);
        assertEquals(0, d.ui.part);
        assertEquals("", d.score().parts().get(0).name());
        d.click(d.ui.side.down.rect);
        assertEquals(1, d.ui.part);
        assertEquals("旋律", d.score().parts().get(0).name());
        // 删除要点两次（3 秒内）
        Score before = d.score();
        d.click(d.ui.side.del.rect);
        assertSame(before, d.score());
        assertTrue(d.ui.side.deleteArmed());
        d.clock.advanceMillis(3500);
        d.frame();
        assertFalse(d.ui.side.deleteArmed());
        d.click(d.ui.side.del.rect);
        assertSame(before, d.score(), "超时后第一次点击重新进入确认状态");
        d.clock.advanceMillis(1000);
        d.click(d.ui.side.del.rect);
        assertEquals(1, d.score().parts().size());
        assertEquals(0, d.ui.part);
        assertFalse(d.ui.side.del.enabled, "最后一个声部不能删");
    }

    @Test
    void deletingLastPartRefusedWithError() {
        Driver d = new Driver(UiFixtures.twinkle());
        Score before = d.score();
        d.ui.deletePart();
        d.frame();
        assertSame(before, d.score());
        assertEquals(ScoreOps.ERR_LAST_PART, d.ui.status.key());
        assertEquals(StatusLine.Level.ERROR, d.ui.status.level());
    }

    @Test
    void selectPartClearsSelectionAndInstrumentStaffControls() {
        Driver d = new Driver(UiFixtures.threeParts()).mode(EditorMode.SELECT);
        float[] p = d.head(0, 0, 60);
        d.click(p[0], p[1]);
        assertFalse(d.sel().isEmpty());
        d.click(d.ui.side.partRow(2));
        assertEquals(2, d.ui.part);
        assertTrue(d.sel().isEmpty());
        // 乐器下拉：选第 6 项
        d.click(d.ui.side.instrument.rect);
        Dropdown dd = d.ui.dropdown();
        assertNotNull(dd);
        int idx = dd.scroll() + 1;
        d.click(dd.rowRect(idx));
        assertNull(d.ui.dropdown());
        assertEquals(idx, d.score().parts().get(2).defaultInstrument());
        // 低音声部（音都在中央 C 以下）：三个按钮都能点——音低不等于只能写在低音谱表（决策 #51）
        assertTrue(d.ui.side.staffTreble.enabled);
        assertTrue(d.ui.side.staffBass.enabled);
        assertTrue(d.ui.side.staffGrand.enabled);
        Score bassBefore = d.score();
        // 低音 → 两行：这个声部写在低音谱表上，音都留在下面一行
        d.click(d.ui.side.staffGrand.rect);
        assertEquals(StaffType.GRAND, d.score().parts().get(2).staffType());
        assertTrue(ScoreQuery.staffIsEmpty(d.score().parts().get(2), 0));
        // 两行 → 低音：回到原来的样子
        d.click(d.ui.side.staffBass.rect);
        assertEquals(bassBefore.parts().get(2), d.score().parts().get(2));
        // 低音 → 高音：可以，只换谱号；再回低音也可以
        d.click(d.ui.side.staffTreble.rect);
        assertEquals(StaffType.SINGLE_TREBLE, d.score().parts().get(2).staffType());
        assertTrue(d.ui.side.staffBass.enabled);
        d.click(d.ui.side.staffBass.rect);
        assertEquals(bassBefore.parts().get(2), d.score().parts().get(2));
        // 旋律声部（音都在中央 C 及以上）：“低音”是灰的，停上去说明原因，点了没反应
        d.click(d.ui.side.partRow(0));
        assertFalse(d.ui.side.staffBass.enabled);
        assertTrue(d.ui.side.staffTreble.enabled);
        UiRect br = d.ui.side.staffBass.rect;
        assertEquals(d.ui.tr(ScoreOps.ERR_STAFF_MOSTLY_HIGH), d.ui.side.tooltipAt(br.x() + br.w() / 2.0, br.y() + br.h() / 2.0));
        Score melodyBefore = d.score();
        d.click(br);
        assertSame(melodyBefore, d.score());
        UiRect tr = d.ui.side.staffTreble.rect;
        assertNull(d.ui.side.tooltipAt(tr.x() + tr.w() / 2.0, tr.y() + tr.h() / 2.0), "the treble button never needs a reason");
        // 两行都有音、多数音在中央 C 以上的声部：“低音”是灰的；改成高音时两行合到一行（合不成一条的作为两条旋律线）
        d.click(d.ui.side.partRow(1));
        Part piano = d.score().parts().get(1);
        assertEquals(StaffType.GRAND, piano.staffType());
        assertFalse(d.ui.side.staffBass.enabled);
        assertTrue(d.ui.side.staffTreble.enabled);
        d.click(d.ui.side.staffTreble.rect);
        assertEquals(StaffType.SINGLE_TREBLE, d.score().parts().get(1).staffType());
        assertEquals(2, d.score().parts().get(1).voices().size());
        // 再改成两行：和原来一样
        d.click(d.ui.side.staffGrand.rect);
        assertEquals(piano, d.score().parts().get(1));
    }

    @Test
    void newPartUsesCurrentInstrument() {
        Driver d = new Driver(UiFixtures.threeParts());
        d.click(d.ui.side.partRow(2));
        d.click(d.ui.side.add.rect);
        assertEquals(4, d.score().parts().size());
        assertEquals(7, d.score().parts().get(3).defaultInstrument());
        assertEquals(StaffType.SINGLE_TREBLE, d.score().parts().get(3).staffType());
        assertEquals(3, d.ui.part);
    }

    // ================================================================== 乐谱设置

    @Test
    void pickupControlShiftsNotesAndRefusesWhenItCannot() {
        Driver d = new Driver(UiFixtures.twinkle());
        Score s0 = d.score();
        int firstTick = s0.parts().get(0).voices().get(0).events().get(0).tick();
        assertEquals(0, s0.pickupTicks());
        assertFalse(d.ui.side.pickMinus.enabled);
        d.click(d.ui.side.pickPlus.rect);
        assertEquals(240, d.score().pickupTicks());
        d.click(d.ui.side.pickPlus.rect);
        assertEquals(480, d.score().pickupTicks());
        assertEquals(firstTick + 480, d.score().parts().get(0).voices().get(0).events().get(0).tick());
        assertEquals("1/4", d.ui.side.pickupText(d.score()));
        // 撤销两次回到原样
        d.ui.session.undo();
        d.ui.session.undo();
        assertEquals(s0, d.score());
        // 弱起里放一个音之后，不能再缩短
        d.click(d.ui.side.pickPlus.rect);
        assertTrue(d.ui.edit(s -> io.github.ch3225.fifteenkey.core.edit.ScoreOps.putNote(s, 0, 0, 0,
                new io.github.ch3225.fifteenkey.core.score.NotatedValue(io.github.ch3225.fifteenkey.core.score.NotatedValue.EIGHTH, 0),
                60, null, 90)));
        Score before = d.score();
        d.click(d.ui.side.pickMinus.rect);
        assertSame(before, d.score());
        assertEquals(240, d.score().pickupTicks());
    }
    @Test
    void timeKeyTempoTitleControls() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.click(d.ui.side.numPlus.rect);
        assertEquals(5, d.score().timeSigs().changeAtMeasure(0).num());
        d.click(d.ui.side.numMinus.rect);
        d.click(d.ui.side.numMinus.rect);
        assertEquals(3, d.score().timeSigs().changeAtMeasure(0).num());
        d.click(d.ui.side.den.rect);
        assertEquals(8, d.score().timeSigs().changeAtMeasure(0).den());
        d.click(d.ui.side.den.rect);
        d.click(d.ui.side.den.rect);
        assertEquals(2, d.score().timeSigs().changeAtMeasure(0).den());
        d.click(d.ui.side.tempoPlus.rect);
        assertEquals(12400, d.score().tempo().initialBpm100());
        d.click(d.ui.side.tempoMinus.rect);
        d.click(d.ui.side.tempoMinus.rect);
        assertEquals(11600, d.score().tempo().initialBpm100());
        // 输入速度
        d.click(d.ui.side.tempoField.rect);
        d.key(Keys.BACKSPACE);
        d.key(Keys.BACKSPACE);
        d.key(Keys.BACKSPACE);
        d.type("9a0");
        d.key(Keys.ENTER);
        assertEquals(9000, d.score().tempo().initialBpm100());
        Score before = d.score();
        d.click(d.ui.side.tempoField.rect);
        d.key(Keys.BACKSPACE);
        d.key(Keys.BACKSPACE);
        d.type("500");
        d.key(Keys.ENTER);
        assertSame(before, d.score());
        assertEquals(ScoreOps.ERR_TEMPO_OUT_OF_RANGE, d.ui.status.key());
        assertEquals("90", d.ui.side.tempoField.text(), "失败后显示回乐谱里的值");
        // 调号下拉
        d.click(d.ui.side.key.rect);
        Dropdown dd = d.ui.dropdown();
        int idx = dd.scroll();
        d.click(dd.rowRect(idx));
        assertEquals(idx - 7, d.score().keySigs().fifthsAt(0));
        // 标题
        d.click(d.ui.side.titleField.rect);
        for (int i = 0; i < 3; i++) d.key(Keys.BACKSPACE);
        d.type("Little Star");
        d.key(Keys.ENTER);
        assertEquals("Little Star", d.score().meta().title());
    }

    @Test
    void numeratorLimits() {
        Driver d = new Driver(UiFixtures.twinkle());
        for (int i = 0; i < 12; i++) d.ui.changeNumerator(1);
        assertEquals(12, d.score().timeSigs().changeAtMeasure(0).num());
        d.frame();
        assertFalse(d.ui.side.numPlus.enabled);
        for (int i = 0; i < 15; i++) d.ui.changeNumerator(-1);
        assertEquals(1, d.score().timeSigs().changeAtMeasure(0).num());
        for (int i = 0; i < 80; i++) d.ui.changeTempo(-4);
        assertEquals(2000, d.score().tempo().initialBpm100());
    }

    // ================================================================== 保存

    @Test
    void saveFlowSuccessAndFailure() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        assertTrue(d.ui.bottom.dirtyRect.isEmpty());
        d.clickStaff(W, 0, 0);
        assertTrue(d.ui.session.isDirty());
        assertFalse(d.ui.bottom.dirtyRect.isEmpty(), "未保存标记");
        assertTrue(d.key(Keys.S, Keys.MOD_CONTROL));
        d.click(d.ui.bottom.save.rect);
        assertEquals(1, d.host.saved.size(), "保存中再按不会重复保存");
        assertEquals("fifteen_key_ensemble.editor.saving", d.ui.status.key());
        d.ui.onSaveResult(false, -1, "fifteen_key_ensemble.editor.error.write_failed");
        d.frame();
        assertTrue(d.ui.session.isDirty());
        assertEquals(StatusLine.Level.ERROR, d.ui.status.level());
        assertEquals("fifteen_key_ensemble.editor.error.write_failed", d.ui.status.key());
        d.click(d.ui.bottom.save.rect);
        assertEquals(2, d.host.saved.size());
        d.ui.onSaveResult(true, 4, "fifteen_key_ensemble.editor.saved");
        d.frame();
        assertFalse(d.ui.session.isDirty());
        assertTrue(d.ui.bottom.dirtyRect.isEmpty());
        assertEquals(StatusLine.Level.OK, d.ui.status.level());
    }

    @Test
    void editDuringSaveKeepsDirty() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        d.clickStaff(W, 0, 0);
        d.key(Keys.S, Keys.MOD_CONTROL);
        d.clickStaff(W + Q, 0, 6);
        assertNotEquals(d.host.saved.get(0), d.score());
        d.ui.onSaveResult(true, 4, "fifteen_key_ensemble.editor.saved");
        assertTrue(d.ui.session.isDirty());
    }

    @Test
    void onCloseSavesOnlyWhenDirty() {
        Driver clean = new Driver(UiFixtures.twinkle());
        clean.ui.onClose();
        assertTrue(clean.host.saved.isEmpty());

        Driver dirty = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        dirty.clickStaff(W, 0, 0);
        dirty.key(Keys.SPACE);
        dirty.ui.onClose();
        assertEquals(1, dirty.host.saved.size());
        assertEquals(dirty.score(), dirty.host.saved.get(0));
        assertFalse(dirty.ui.playback.playing());
        assertTrue(dirty.host.calls.contains("alloff"));
        assertTrue(dirty.host.calls.contains("off 0 64"), "试听音被松开");
    }

    // ================================================================== 播放

    @Test
    void playbackAllPartsWithOwnInstruments() {
        Driver d = new Driver(UiFixtures.threeParts());
        assertTrue(d.key(Keys.SPACE));
        assertTrue(d.ui.playback.playing());
        // 起点 tick 0 上的音（同一时刻按声部、音高排序）：旋律 C4（乐器 0）、钢琴 48 55 72 76（乐器 1）、贝斯 36（乐器 7）
        assertEquals(List.of("on 0 60 100", "on 1 48 100", "on 1 55 100", "on 1 72 100", "on 1 76 100", "on 7 36 100"),
                d.host.calls);
        d.host.calls.clear();
        // ♩=96：一拍 0.625 秒
        d.advance(600);
        assertTrue(d.host.calls.isEmpty());
        d.advance(30);
        assertEquals(List.of("off 0 60", "off 7 36", "on 0 60 100", "on 7 43 100"), d.host.calls);
        float ph = d.ui.playback.playheadTick(d.clock.t);
        assertEquals(Q * 630 / 625f, ph, 1f);
        d.advance(60_000);
        assertFalse(d.ui.playback.playing(), "播完自动停止");
        assertEquals("alloff", d.host.calls.get(d.host.calls.size() - 1));
    }

    @Test
    void playbackStartsAtMarkerAndStopsOnSpace() {
        Driver d = new Driver(UiFixtures.twinkle());
        float[] p = d.head(0, W + Q, 69);
        d.click(p[0], p[1]); // 浏览模式：播放位置移到第 2 小节第 2 拍
        assertEquals(W + Q, d.ui.playPos);
        d.host.calls.clear();
        d.key(Keys.SPACE);
        assertEquals(List.of("on 0 69 100"), d.host.ons(), "恰好从播放位置开始，前面的音都不响");
        d.advance(100);
        d.key(Keys.SPACE);
        assertFalse(d.ui.playback.playing());
        assertTrue(d.host.calls.contains("off 0 69"));
        assertEquals("alloff", d.host.calls.get(d.host.calls.size() - 1));
        assertEquals(W + Q, d.ui.playPos, "停止后播放位置不变");
    }

    @Test
    void editingStopsPlayback() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        d.click(d.ui.bottom.play.rect);
        assertTrue(d.ui.playback.playing());
        d.clickStaff(9 * W, 0, 2);
        assertFalse(d.ui.playback.playing());
        assertTrue(d.host.calls.contains("alloff"));
        assertNotNull(d.chordAt(0, 0, 9 * W));
    }

    @Test
    void nothingToPlay() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.key(Keys.SPACE);
        assertFalse(d.ui.playback.playing());
        assertEquals("fifteen_key_ensemble.editor.ui.status.nothing_to_play", d.ui.status.key());
    }

    // ================================================================== 布局

    @Test
    void layoutFitsEveryWindowSize() {
        int[][] sizes = {{427, 240}, {480, 270}, {640, 360}, {854, 480}, {960, 540}, {1280, 720}, {1920, 1080}};
        for (float widen : new float[]{1f, 1.3f}) {
            for (int[] sz : sizes) {
                Driver d = new Driver(UiFixtures.threeParts(), sz[0], sz[1]);
                d.resize(sz[0], sz[1], widen);
                String tag = sz[0] + "x" + sz[1] + " ×" + widen;
                UiRect win = new UiRect(0, 0, sz[0], sz[1]);
                List<UiRect> regions = d.ui.regions();
                for (UiRect r : regions) {
                    assertFalse(r.isEmpty(), tag);
                    assertTrue(r.inside(win), tag + " 区域出界 " + r);
                }
                for (int i = 0; i < regions.size(); i++) {
                    for (int j = i + 1; j < regions.size(); j++) {
                        assertFalse(regions.get(i).overlaps(regions.get(j)), tag + " 区域重叠 " + i + "/" + j);
                    }
                }
                for (UiRect r : d.ui.side.controlRects()) {
                    assertTrue(r.inside(d.ui.side.rect), tag + " 左侧控件出界 " + r);
                }
                List<Button> tb = d.ui.toolbar.all();
                for (int i = 0; i < tb.size(); i++) {
                    assertTrue(tb.get(i).rect.inside(d.ui.toolbar.rect), tag + " 工具栏按钮出界");
                    if (i > 0) assertTrue(tb.get(i - 1).rect.right() <= tb.get(i).rect.x(), tag + " 工具栏按钮重叠");
                }
                for (Button b : List.of(d.ui.bottom.play, d.ui.bottom.save)) {
                    assertTrue(b.rect.inside(d.ui.bottom.rect), tag);
                }
                assertFalse(d.ui.bottom.statusRect.overlaps(d.ui.bottom.save.rect), tag);
                assertFalse(d.ui.bottom.statusRect.overlaps(d.ui.bottom.play.rect), tag);
                // 打开下拉也不出窗口
                d.click(d.ui.side.instrument.rect);
                assertTrue(d.ui.dropdown().popup().inside(win), tag + " 下拉出界");
                d.key(Keys.ESCAPE);
                assertEquals(0, d.canvas.outOfWindow, tag + " 有绘制超出窗口");
                // 最小的窗口里谱面也要够写：至少 200 宽
                assertTrue(d.ui.paper.rect.w() >= 200, tag);
            }
        }
    }

    @Test
    void triplets() {
        Driver d = new Driver(EditorDefaults.blankScore()).mode(EditorMode.INSERT);
        d.key(Keys.KEY_0 + 4); // 八分
        assertTrue(d.key(Keys.T));
        assertTrue(d.ui.toolbar.triplet.selected);
        d.clickStaff(640, 0, 4);
        assertEquals(160, d.chordAt(0, 0, 640).duration());
        assertEquals(new NoteRef(0, 0, 640, 71), d.ui.lastPlaced);
        d.key(Keys.UP);
        assertNotNull(d.chordAt(0, 0, 640), "刚放下的音照样能调");
        d.key(Keys.T);
        assertFalse(d.ui.triplet);
        d.clickStaff(800, 0, 2); // 开关关了，但这里已经是八分三连音：接着写
        assertEquals(160, d.chordAt(0, 0, 800).duration());
        d.clickStaff(960, 0, 2); // 别处是普通八分
        assertEquals(240, d.chordAt(0, 0, 960).duration());
        d.key(Keys.KEY_0 + 5); // 四分：右键仍点得到三连音里的音
        float[] h = d.head(0, 800, 67);
        d.rightClick(h[0], h[1]);
        assertNull(d.chordAt(0, 0, 800));
        assertNotNull(d.chordAt(0, 0, 640));
        d.key(Keys.T);
        d.key(Keys.PERIOD);
        assertFalse(d.ui.triplet, "附点和三连音只能开一个");
        d.key(Keys.T);
        assertFalse(d.ui.dotted);
        d.key(Keys.KEY_7);
        assertFalse(d.ui.triplet, "全音符没有三连音");
        assertFalse(d.key(Keys.T));
        d.key(Keys.KEY_0 + 5);
        d.key(Keys.T);
        d.mode(EditorMode.SELECT);
        assertFalse(d.ui.triplet, "离开插入模式就关掉");
    }

    @Test
    void hintsHiddenBeforeButtonsShrink() {
        Driver d = new Driver(UiFixtures.twinkle(), 427, 240);
        d.resize(427, 240, 6f);
        Button q = d.ui.toolbar.durations[2];
        assertFalse(q.showHint, "放不下时先藏按键提示");
        Driver big = new Driver(UiFixtures.twinkle(), 960, 540);
        assertTrue(big.ui.toolbar.durations[2].showHint);
    }

    @Test
    void layoutMinMeasuresLeavesFourEmpty() {
        assertEquals(4, PaperView.minMeasures(EditorDefaults.blankScore()));
        assertEquals(12, PaperView.minMeasures(UiFixtures.twinkle()));
        Score s = ScoreOps.putNote(EditorDefaults.blankScore(), 0, 0, W + Q, new NotatedValue(2, 0), 60, null, 100);
        assertEquals(6, PaperView.minMeasures(s));
    }

    @Test
    void staffSpaceIsWholePhysicalPixels() {
        Driver d = new Driver(UiFixtures.twinkle());
        float s = d.ui.paper.staffSpace();
        assertEquals(5f, s, 0.001f);
        d.ui.paper.setPixelScale(3f);
        assertEquals(5f, d.ui.paper.staffSpace(), 0.001f);
        d.ui.paper.setPixelScale(1.5f);
        float s2 = d.ui.paper.staffSpace();
        assertEquals(0f, (s2 * 1.5f) % 1f, 0.0001f);
    }

    @Test
    void staffSpaceAtLeastEightPhysicalPixels() {
        Driver d = new Driver(UiFixtures.twinkle());
        int[] expectPx = {8, 10, 15, 20}; // 像素缩放 1..4：max(round(5 × ps), 8)
        for (int ps = 1; ps <= 4; ps++) {
            d.ui.paper.setPixelScale(ps);
            float px = d.ui.paper.staffSpace() * ps;
            assertEquals(expectPx[ps - 1], px, 0.0001f, "像素缩放 " + ps);
            assertEquals(0f, px % 1f, 0.0001f, "整数个物理像素");
            assertTrue(px >= 8f - 0.0001f, "至少 8 个物理像素");
        }
    }

    // ================================================================== 插入模式的目标（吸附 tick + 谱表位置），选择模式的点选

    @Test
    void secondChordByClickingDirectly() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 5); // C5
        d.clickStaff(0, 0, 6); // 同一拍上方一格 D5
        assertEquals(List.of(72, 74), midis(d.chordAt(0, 0, 0)));
        assertEquals(new NoteRef(0, 0, 0, 74), d.ui.lastPlaced);
    }

    @Test
    void clickingExistingHeadSelectsInSelectModeOnly() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        Score before = d.score();
        float[] p = d.head(0, 2 * Q, 67);
        d.click(p[0], p[1]);
        assertSame(before, d.score());
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 2 * Q, 67)), d.sel());
        // 插入模式：点同一个符头（同音高、同时值）= 再放一次，乐谱不变，也不选中
        d.mode(EditorMode.INSERT);
        d.clickStaff(2 * Q, 0, 2);
        assertSame(before, d.score());
        assertTrue(d.sel().isEmpty());
        assertFalse(d.ui.session.canUndo());
    }

    @Test
    void oneStepAboveExistingHeadPlacesAndShowsGhost() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        float[] on = d.ui.paper.pointFor(2 * Q, 0, 2);
        PaperView.Target onHead = d.ui.paper.targetAt(on[0] + 1, on[1]);
        assertEquals(new NoteRef(0, 0, 2 * Q, 67), onHead.head(), "已有符头上：右键会删它");
        float[] above = d.ui.paper.pointFor(2 * Q, 0, 3);
        PaperView.Target t = d.ui.paper.targetAt(above[0] + 1, above[1]);
        assertNotNull(t);
        assertNull(t.head());
        assertEquals(69, t.midi());
        d.clickStaff(2 * Q, 0, 3);
        assertEquals(List.of(67, 69), midis(d.chordAt(0, 0, 2 * Q)));
        assertEquals(new NoteRef(0, 0, 2 * Q, 69), d.ui.lastPlaced);
    }

    @Test
    void otherGridPointSamePitchPlaces() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        d.key(Keys.KEY_0 + 4); // 八分
        d.clickStaff(2 * Q + 240, 0, 2); // 同音高、后半拍：吸附到别的 tick
        assertEquals(List.of(67), midis(d.chordAt(0, 0, 2 * Q + 240)));
        assertEquals(240, d.chordAt(0, 0, 2 * Q).duration(), "前面的音被截短");
        assertEquals(new NoteRef(0, 0, 2 * Q + 240, 67), d.ui.lastPlaced);
    }

    @Test
    void rightClickOnSecondRemovesOnlyThatPitch() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 5);
        d.clickStaff(0, 0, 6);
        Score chord = d.score();
        float[] empty = d.ui.paper.pointFor(0, 0, 8);
        d.rightClick(empty[0] + 1, empty[1]); // 目标上没有符头：什么也不做
        assertSame(chord, d.score());
        float[] p = d.ui.paper.pointFor(0, 0, 6);
        d.rightClick(p[0] + 1, p[1]);
        assertEquals(List.of(72), midis(d.chordAt(0, 0, 0)));
    }

    @Test
    void dragSecondAfterSelectIsOneUndoStep() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 5);
        d.clickStaff(0, 0, 6);
        Score chord = d.score();
        d.mode(EditorMode.SELECT);
        float[] p = d.head(0, 0, 72);
        d.ui.mouseClicked(p[0], p[1], 0);
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 0, 72)), d.sel());
        assertSame(chord, d.score());
        float half = d.ui.paper.staffSpace() / 2f;
        d.ui.mouseDragged(p[0], p[1] + half, 0, 0, half);
        d.ui.mouseDragged(p[0], p[1] + 2 * half, 0, 0, half);
        d.ui.mouseReleased(p[0], p[1] + 2 * half, 0);
        d.frame();
        assertEquals(List.of(69, 74), midis(d.chordAt(0, 0, 0)));
        assertEquals(java.util.Set.of(new NoteRef(0, 0, 0, 69)), d.sel());
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(chord, d.score(), "一次撤销回到拖动前");
    }

    @Test
    void tiedContinuationSelectsItsNote() {
        // 第 2 小节第 3 拍起的全音符 G4，延到第 3 小节（第 3 小节开头画成延音片段）
        Score s = ScoreOps.putNote(EditorDefaults.blankScore(), 0, 0, W + 2 * Q, new NotatedValue(NotatedValue.WHOLE, 0),
                67, null, 100);
        Driver d = new Driver(s).mode(EditorMode.SELECT);
        Score before = d.score();
        d.clickStaff(2 * W, 0, 2);
        assertSame(before, d.score(), "点延音片段是选中");
        assertEquals(java.util.Set.of(new NoteRef(0, 0, W + 2 * Q, 67)), d.sel());
        // 插入模式：片段中间（第 3 小节第 2 拍）放音
        d.mode(EditorMode.INSERT);
        d.clickStaff(2 * W + Q, 0, 2);
        assertNotSame(before, d.score());
    }

    // ================================================================== 目标 tick：格点 ∪ 已画元素的起点

    /** 第 1 小节第 2 拍后半拍（反拍八分）上一个八分 G4。 */
    static Score offBeatEighth() {
        return ScoreOps.putNote(EditorDefaults.blankScore(), 0, 0, Q + Q / 2, new NotatedValue(NotatedValue.EIGHTH, 0),
                67, null, 100);
    }

    @Test
    void offBeatEighthSelectableWithQuarterValue() {
        Driver d = new Driver(offBeatEighth()).mode(EditorMode.SELECT);
        assertEquals(NotatedValue.QUARTER, d.ui.durType);
        Score before = d.score();
        d.clickStaff(Q + Q / 2, 0, 2);
        assertSame(before, d.score());
        assertEquals(java.util.Set.of(new NoteRef(0, 0, Q + Q / 2, 67)), d.sel());
        // 直接点在符头中心也一样
        d.ui.clearSelection();
        float[] h = d.head(0, Q + Q / 2, 67);
        d.click(h[0], h[1]);
        assertSame(before, d.score());
        assertEquals(java.util.Set.of(new NoteRef(0, 0, Q + Q / 2, 67)), d.sel());
    }

    @Test
    void quarterPlacedAtExistingOffBeatPosition() {
        Driver d = new Driver(offBeatEighth()).mode(EditorMode.INSERT);
        d.clickStaff(Q + Q / 2, 0, 4); // 同一反拍、B4：放四分，覆盖原来的八分
        ChordEvent c = d.chordAt(0, 0, Q + Q / 2);
        assertNotNull(c);
        assertEquals(Q, c.duration());
        assertEquals(List.of(71), midis(c));
        assertEquals(new NoteRef(0, 0, Q + Q / 2, 71), d.ui.lastPlaced);
    }

    @Test
    void emptyMeasureStillSnapsToGrid() {
        Driver d = new Driver(offBeatEighth()).mode(EditorMode.INSERT);
        // 第 2 小节是空的：第 2 拍与第 3 拍之间偏第 2 拍的位置 → 第 2 拍
        float[] a = d.ui.paper.pointFor(W + Q, 0, 2);
        float[] b = d.ui.paper.pointFor(W + 2 * Q, 0, 2);
        PaperView.Target t = d.ui.paper.targetAt(a[0] + 0.3f * (b[0] - a[0]), a[1]);
        assertNotNull(t);
        assertEquals(W + Q, t.tick());
        d.click(a[0] + 0.3f * (b[0] - a[0]), a[1]);
        ChordEvent c = d.chordAt(0, 0, W + Q);
        assertNotNull(c);
        assertEquals(Q, c.duration());
        assertEquals(List.of(67), midis(c));
    }

    @Test
    void wheelOnlyOverSelectedHead() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 5);
        d.clickStaff(0, 0, 6);
        d.mode(EditorMode.SELECT);
        d.clickHead(0, 0, 74); // 选中 D5
        float[] c5 = d.head(0, 0, 72);
        d.ui.mouseScrolled(c5[0], c5[1], 1); // 在 C5 上：不是选中的音，滚动谱面
        d.frame();
        assertEquals(List.of(72, 74), midis(d.chordAt(0, 0, 0)));
        float[] d5 = d.head(0, 0, 74);
        d.ui.mouseScrolled(d5[0], d5[1], 1);
        d.frame();
        assertEquals(List.of(72, 75), midis(d.chordAt(0, 0, 0)));
    }

    // ================================================================== 下拉不挡下方栏、不出窗口

    @Test
    void dropdownsStayAboveBottomBar() {
        int[][] sizes = {{427, 240}, {480, 270}, {640, 360}, {854, 480}, {1920, 1080}};
        for (float widen : new float[]{1f, 1.3f}) {
            for (int[] sz : sizes) {
                for (int which = 0; which < 2; which++) {
                    Driver d = new Driver(UiFixtures.twinkle(), sz[0], sz[1]);
                    d.resize(sz[0], sz[1], widen);
                    Button anchor = which == 0 ? d.ui.side.instrument : d.ui.side.key;
                    d.click(anchor.rect);
                    Dropdown dd = d.ui.dropdown();
                    assertNotNull(dd);
                    String tag = sz[0] + "x" + sz[1] + " ×" + widen + " #" + which;
                    UiRect pop = dd.popup();
                    assertTrue(pop.inside(new UiRect(0, 0, sz[0], sz[1])), tag + " 出窗口 " + pop);
                    assertTrue(pop.bottom() < d.ui.bottom.rect.y(), tag + " 挡住下方栏 " + pop);
                    boolean up = pop.bottom() <= anchor.rect.y();
                    int below = d.ui.bottom.rect.y() - anchor.rect.bottom(), above = anchor.rect.y();
                    if (up) assertTrue(above > below, tag + " 下方更宽却向上");
                    if (!up && dd.visibleRows() < dd.items.size()) {
                        // 向下且放不下全部：上方（到窗口顶）也不会放得下更多行
                        assertTrue((anchor.rect.y() - 6) / d.ui.side.rowH <= dd.visibleRows(), tag + " 上方更宽却向下");
                    }
                    assertEquals(0, d.canvas.outOfWindow, tag);
                }
            }
        }
    }
}
