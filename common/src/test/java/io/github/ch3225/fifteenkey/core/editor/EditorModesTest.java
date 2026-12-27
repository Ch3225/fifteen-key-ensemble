package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.NoteRef;
import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.editor.ScoreEditorUiTest.Driver;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.github.ch3225.fifteenkey.core.editor.ScoreEditorUiTest.midis;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.H;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.Q;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.W;
import static org.junit.jupiter.api.Assertions.*;

/** 三种模式（浏览 / 选择 / 插入）、多选与整组操作、剪贴板、播放位置（决策 #9）。 */
class EditorModesTest {
    static NoteRef r(int part, int voice, int tick, int midi) {
        return new NoteRef(part, voice, tick, midi);
    }

    static NoteRef r(int tick, int midi) {
        return r(0, 0, tick, midi);
    }

    // ================================================================== 模式切换

    @Test
    void defaultModeDependsOnNotes() {
        assertEquals(EditorMode.VIEW, new Driver(UiFixtures.twinkle()).ui.mode);
        assertEquals(EditorMode.INSERT, new Driver(EditorDefaults.blankScore()).ui.mode);
        assertFalse(ScoreEditorUi.hasNotes(EditorDefaults.blankScore()));
    }

    @Test
    void modeKeysAndButtons() {
        Driver d = new Driver(UiFixtures.twinkle());
        assertTrue(d.key(Keys.S));
        assertEquals(EditorMode.SELECT, d.ui.mode);
        assertTrue(d.ui.toolbar.modeButton(EditorMode.SELECT).selected, "当前模式用强调色");
        assertFalse(d.ui.toolbar.modeButton(EditorMode.VIEW).selected);
        assertTrue(d.key(Keys.N));
        assertEquals(EditorMode.INSERT, d.ui.mode);
        assertTrue(d.key(Keys.V));
        assertEquals(EditorMode.VIEW, d.ui.mode);
        d.click(d.ui.toolbar.modeButton(EditorMode.INSERT).rect);
        assertEquals(EditorMode.INSERT, d.ui.mode);
        assertEquals("fifteen_key_ensemble.editor.ui.hint_insert", d.ui.hintKey());
        d.key(Keys.KEY_0);
        assertEquals("fifteen_key_ensemble.editor.ui.hint_insert_rest", d.ui.hintKey());
        // 输入框有焦点时 S/N/V 进输入框，不切模式
        d.key(Keys.V);
        d.click(d.ui.side.titleField.rect);
        assertTrue(d.key(Keys.S));
        assertEquals(EditorMode.VIEW, d.ui.mode);
    }

    @Test
    void viewModeDisablesEditingButtonsAndKeys() {
        Driver d = new Driver(UiFixtures.twinkle());
        Toolbar tb = d.ui.toolbar;
        for (Button b : tb.durations) assertFalse(b.enabled);
        for (Button b : List.of(tb.dot, tb.rest, tb.sharp, tb.flat, tb.natural, tb.undo, tb.redo)) {
            assertFalse(b.enabled);
        }
        d.click(tb.durations[0].rect);
        assertEquals(2, d.ui.durType, "不可用的按钮点了没用");
        assertFalse(d.key(Keys.KEY_0 + 6));
        assertFalse(d.key(Keys.KEY_0));
        assertFalse(d.key(Keys.PERIOD));
        assertEquals(2, d.ui.durType);
        assertFalse(d.ui.restMode);
        for (EditorMode m : List.of(EditorMode.SELECT, EditorMode.INSERT)) {
            d.mode(m);
            assertTrue(tb.durations[0].enabled, m.toString());
            assertTrue(tb.rest.enabled && tb.sharp.enabled && tb.dot.enabled, m.toString());
        }
        // 撤销/重做在选择、插入模式下可用，浏览模式下不可用
        d.clickStaff(9 * W, 0, 2);
        assertTrue(tb.undo.enabled);
        d.mode(EditorMode.SELECT);
        assertTrue(tb.undo.enabled);
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertNull(d.chordAt(0, 0, 9 * W));
        d.mode(EditorMode.VIEW);
        assertFalse(tb.redo.enabled);
        assertFalse(d.key(Keys.Y, Keys.MOD_CONTROL));
        assertNull(d.chordAt(0, 0, 9 * W));
    }

    @Test
    void viewNeverChangesTheScore() {
        Driver d = new Driver(UiFixtures.twinkle());
        Score before = d.score();
        float[] p = d.head(0, 2 * Q, 67);
        d.click(p[0], p[1]);
        d.rightClick(p[0], p[1]);
        d.drag(p[0], p[1], p[0], p[1] - 20);
        d.clickStaff(9 * W, 0, 4);
        UiRect r = d.ui.paper.rect;
        d.drag(r.x() + 3, r.y() + 3, r.right() - 6, r.bottom() - 6);
        for (int k : new int[]{Keys.DELETE, Keys.BACKSPACE, Keys.UP, Keys.DOWN, Keys.KEY_0 + 5}) d.key(k);
        for (int k : new int[]{Keys.UP, Keys.V, Keys.A, Keys.X, Keys.Z}) d.key(k, Keys.MOD_CONTROL);
        d.ui.mouseScrolled(p[0], p[1], 1);
        assertEquals(EditorMode.VIEW, d.ui.mode);
        assertSame(before, d.score());
        assertFalse(d.ui.session.canUndo());
        assertTrue(d.sel().isEmpty());
    }

    @Test
    void viewClickMovesMarkerSnapsAndSoundsThatStaff() {
        Driver d = new Driver(UiFixtures.twinkle());
        assertEquals(0, d.ui.playPos);
        float[] p = d.head(0, W + Q, 69);
        d.click(p[0], p[1]);
        assertEquals(W + Q, d.ui.playPos);
        assertEquals(List.of("on 0 69 100"), d.host.ons());
        // 空小节：吸附到最近的拍
        d.host.calls.clear();
        float[] a = d.ui.paper.pointFor(9 * W + Q, 0, 4), b = d.ui.paper.pointFor(9 * W + 2 * Q, 0, 4);
        d.click(a[0] + 0.3f * (b[0] - a[0]), a[1]);
        assertEquals(9 * W + Q, d.ui.playPos);
        assertTrue(d.host.ons().isEmpty(), "那里没有音");
        // 反拍上的元素起点也是候选
        Driver o = new Driver(ScoreEditorUiTest.offBeatEighth());
        assertEquals(EditorMode.VIEW, o.ui.mode);
        o.clickStaff(Q + Q / 2, 0, 0);
        assertEquals(Q + Q / 2, o.ui.playPos);
        assertEquals(List.of("on 0 67 100"), o.host.ons());
        // 两行谱表：只响点到的那一行在这里开始的音
        Driver g = new Driver(UiFixtures.threeParts());
        g.click(g.ui.side.partRow(1));
        g.clickStaff(0, 1, 4);
        assertEquals(0, g.ui.playPos);
        assertEquals(List.of("on 1 48 100", "on 1 55 100"), g.host.ons());
    }

    @Test
    void insertNeverSelectsAndSelectNeverPlaces() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.INSERT);
        d.clickHead(0, 2 * Q, 67);
        d.clickStaff(9 * W, 0, 4);
        assertTrue(d.sel().isEmpty());
        assertFalse(d.key(Keys.A, Keys.MOD_CONTROL), "插入模式没有全选");
        assertTrue(d.sel().isEmpty());
        assertNotNull(d.chordAt(0, 0, 9 * W));

        Driver s = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        Score before = s.score();
        s.clickHead(0, 0, 60);
        assertEquals(Set.of(r(0, 60)), s.sel());
        s.clickStaff(9 * W, 0, 4); // 空白谱表
        assertSame(before, s.score(), "选择模式点空白不放音");
        assertTrue(s.sel().isEmpty(), "取消选中");
        assertEquals(9 * W, s.ui.playPos, "并移动播放位置");
        s.rightClick(s.head(0, 0, 60)[0], s.head(0, 0, 60)[1]);
        assertSame(before, s.score());
    }

    @Test
    void ghostOnlyInInsertMode() {
        for (EditorMode m : EditorMode.values()) {
            Driver d = new Driver(UiFixtures.twinkle()).mode(m);
            float[] p = d.ui.paper.pointFor(9 * W, 0, 4);
            d.ui.render(d.canvas, Math.round(p[0] + 1), Math.round(p[1]));
            assertEquals(m == EditorMode.INSERT, d.ui.paper.drawnGhost != null, m.toString());
        }
    }

    // ================================================================== Esc

    @Test
    void escapeChain() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.click(d.ui.side.key.rect);
        assertNotNull(d.ui.dropdown());
        assertTrue(d.key(Keys.ESCAPE));
        assertNull(d.ui.dropdown(), "先关下拉");
        assertEquals(EditorMode.SELECT, d.ui.mode);
        d.click(d.ui.side.nameField.rect);
        assertTrue(d.key(Keys.ESCAPE));
        assertNull(d.ui.focusedField(), "再离开输入框");
        d.clickHead(0, 0, 60);
        assertTrue(d.key(Keys.ESCAPE));
        assertTrue(d.sel().isEmpty(), "再取消选中");
        assertTrue(d.key(Keys.ESCAPE));
        assertEquals(EditorMode.VIEW, d.ui.mode, "再回浏览");
        assertFalse(d.key(Keys.ESCAPE), "浏览模式没有可取消的：交给外壳关界面");
    }

    // ================================================================== 多选

    @Test
    void ctrlAndShiftClickToggle() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] b = d.head(0, Q, 60), c = d.head(0, 2 * Q, 67), e = d.head(0, W, 69);
        d.clickWith(Keys.LEFT_CONTROL, b[0], b[1]);
        assertEquals(Set.of(r(0, 60), r(Q, 60)), d.sel());
        d.clickWith(Keys.LEFT_SHIFT, c[0], c[1]);
        assertEquals(Set.of(r(0, 60), r(Q, 60), r(2 * Q, 67)), d.sel());
        d.clickWith(Keys.RIGHT_SHIFT, b[0], b[1]);
        assertEquals(Set.of(r(0, 60), r(2 * Q, 67)), d.sel(), "再点一次取消");
        // 松开修饰键后普通单击：只选它
        d.click(e[0], e[1]);
        assertEquals(Set.of(r(W, 69)), d.sel());
        // 修饰键在别的键的修饰位里（例如外壳只转了组合键）
        d.ui.keyPressed(Keys.KEY_0 + 9, 0, Keys.MOD_CONTROL);
        d.click(c[0], c[1]);
        assertEquals(Set.of(r(W, 69), r(2 * Q, 67)), d.sel());
        d.ui.keyReleased(Keys.KEY_0 + 9, 0, 0);
        d.click(c[0], c[1]);
        assertEquals(Set.of(r(2 * Q, 67)), d.sel());
    }

    @Test
    void plainClickOnOneOfSeveralSelectedSelectsOnlyIt() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.key(Keys.A, Keys.MOD_CONTROL);
        assertEquals(28, d.sel().size());
        d.clickHead(0, W, 69);
        assertEquals(Set.of(r(W, 69)), d.sel());
    }

    @Test
    void rectangleSelectsAcrossSystems() {
        Driver d = new Driver(UiFixtures.twinkle(), 640, 900);
        d.mode(EditorMode.SELECT);
        assertTrue(d.ui.paper.layout().systemCount() >= 2, "要跨行");
        UiRect r = d.ui.paper.rect;
        Score before = d.score();
        d.drag(r.x() + 2, r.y() + 2, r.right() - 5, r.bottom() - 3);
        assertSame(before, d.score());
        assertEquals(new HashSet<>(d.ui.allNotesOfPart()), d.sel(), "整页框住 = 全部音（几行都有）");
        assertFalse(d.ui.paper.boxVisible(), "松开后不再画框");
    }

    @Test
    void rectangleSelectsBothStavesOfGrandPart() {
        Driver d = new Driver(UiFixtures.threeParts(), 640, 900);
        d.click(d.ui.side.partRow(1));
        d.mode(EditorMode.SELECT);
        UiRect r = d.ui.paper.rect;
        d.drag(r.x() + 2, r.y() + 2, r.right() - 5, r.bottom() - 3);
        assertEquals(16, d.sel().size());
        assertEquals(new HashSet<>(d.ui.allNotesOfPart()), d.sel());
        assertTrue(d.sel().stream().anyMatch(n -> n.voice() == 1), "下谱表的音也在");
        assertTrue(d.sel().stream().allMatch(n -> n.part() == 1));
    }

    @Test
    void smallRectangleAndAdditiveRectangle() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        float[] a = d.head(0, 0, 60), b = d.head(0, Q, 60);
        d.drag(a[0] - 6, a[1] - 5, b[0] + 4, b[1] + 4);
        assertEquals(Set.of(r(0, 60), r(Q, 60)), d.sel());
        // 按住 Ctrl 再框：加进来
        float[] g1 = d.head(0, 2 * Q, 67), g2 = d.head(0, 3 * Q, 67);
        d.ui.keyPressed(Keys.LEFT_CONTROL, 0, Keys.MOD_CONTROL);
        d.drag(g1[0] - 6, g1[1] - 4, g2[0] + 4, g2[1] + 4);
        d.ui.keyReleased(Keys.LEFT_CONTROL, 0, 0);
        assertEquals(Set.of(r(0, 60), r(Q, 60), r(2 * Q, 67), r(3 * Q, 67)), d.sel());
        // 不按修饰键再框：替换
        d.drag(g1[0] - 6, g1[1] - 4, g2[0] + 4, g2[1] + 4);
        assertEquals(Set.of(r(2 * Q, 67), r(3 * Q, 67)), d.sel());
    }

    @Test
    void selectAllCurrentPartOnly() {
        Driver d = new Driver(UiFixtures.threeParts()).mode(EditorMode.SELECT);
        d.click(d.ui.side.partRow(1));
        assertTrue(d.key(Keys.A, Keys.MOD_CONTROL));
        assertEquals(ScoreQuery.noteCount(d.score().parts().get(1)), d.sel().size());
        assertTrue(d.sel().stream().allMatch(n -> n.part() == 1));
    }

    // ================================================================== 整组操作

    @Test
    void groupPitchKeysAreOneUndoStep() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] g = d.head(0, 2 * Q, 67), a = d.head(0, W, 69);
        d.clickWith(Keys.LEFT_CONTROL, g[0], g[1]);
        d.clickWith(Keys.LEFT_CONTROL, a[0], a[1]);
        Score before = d.score();
        assertTrue(d.key(Keys.UP));
        assertEquals(List.of(61), midis(d.chordAt(0, 0, 0)));
        assertEquals(List.of(68), midis(d.chordAt(0, 0, 2 * Q)));
        assertEquals(List.of(70), midis(d.chordAt(0, 0, W)));
        assertEquals(Set.of(r(0, 61), r(2 * Q, 68), r(W, 70)), d.sel());
        assertTrue(d.key(Keys.UP, Keys.MOD_CONTROL));
        assertEquals(List.of(73), midis(d.chordAt(0, 0, 0)));
        assertEquals(List.of(82), midis(d.chordAt(0, 0, W)));
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(before, d.score(), "每次整组移动是一个撤销步骤");
        assertEquals(Set.of(r(0, 60), r(2 * Q, 67), r(W, 69)), d.sel(), "撤销后选中跟着回来（按音找得到的保留）");
    }

    @Test
    void groupMoveRefusedLeavesScoreUnchanged() {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                UiFixtures.n(0, Q, 60), UiFixtures.n(Q, Q, 120)))));
        Score s = UiFixtures.score("t", 0, TimeSigMap.COMMON, 120, List.of(p));
        Driver d = new Driver(s).mode(EditorMode.SELECT);
        d.key(Keys.A, Keys.MOD_CONTROL);
        Score before = d.score();
        assertTrue(d.key(Keys.UP, Keys.MOD_CONTROL));
        assertSame(before, d.score(), "有一个音移不了：都不动");
        assertEquals("fifteen_key_ensemble.editor.ui.status.group_move_refused", d.ui.status.key());
        assertEquals(StatusLine.Level.ERROR, d.ui.status.level());
        assertEquals(Set.of(r(0, 60), r(Q, 120)), d.sel());
        assertFalse(d.ui.session.canUndo());
    }

    @Test
    void dragMovesWholeSelectionAsOneStep() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] b = d.head(0, Q, 60);
        d.clickWith(Keys.LEFT_CONTROL, b[0], b[1]);
        Score before = d.score();
        float[] a = d.head(0, 0, 60);
        float half = d.ui.paper.staffSpace() / 2f;
        d.ui.mouseClicked(a[0], a[1], 0);
        assertEquals(2, d.sel().size(), "按在已选中的音上：保持整组");
        d.ui.mouseDragged(a[0], a[1] - half, 0, 0, -half);
        d.ui.mouseDragged(a[0], a[1] - 2 * half, 0, 0, -half);
        d.frame();
        assertSame(before, d.score(), "拖动中只是预览");
        d.ui.mouseReleased(a[0], a[1] - 2 * half, 0);
        d.frame();
        assertEquals(List.of(64), midis(d.chordAt(0, 0, 0)));
        assertEquals(List.of(64), midis(d.chordAt(0, 0, Q)));
        assertEquals(Set.of(r(0, 64), r(Q, 64)), d.sel());
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(before, d.score());
        assertFalse(d.ui.session.canUndo());
    }

    @Test
    void durationButtonsChangeSelectedEvents() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] g = d.head(0, 2 * Q, 67);
        d.clickWith(Keys.LEFT_CONTROL, g[0], g[1]);
        Score before = d.score();
        assertTrue(d.key(Keys.KEY_0 + 6)); // 二分
        assertEquals(H, d.chordAt(0, 0, 0).duration());
        assertEquals(H, d.chordAt(0, 0, 2 * Q).duration());
        assertNull(d.chordAt(0, 0, Q), "变长覆盖了后面的音");
        assertNull(d.chordAt(0, 0, 3 * Q));
        assertEquals(Set.of(r(0, 60), r(2 * Q, 67)), d.sel());
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(before, d.score(), "一个撤销步骤");
        // 工具栏按钮：八分
        d.clickHead(0, 0, 60);
        d.click(d.ui.toolbar.durations[3].rect);
        assertEquals(240, d.chordAt(0, 0, 0).duration());
        assertEquals(3, d.ui.durType);
        // 没有选中时只是选时值
        d.key(Keys.ESCAPE);
        Score s2 = d.score();
        d.key(Keys.KEY_0 + 5);
        assertSame(s2, d.score());
        assertEquals(2, d.ui.durType);
    }

    @Test
    void deleteSelection() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] g = d.head(0, 2 * Q, 67);
        d.clickWith(Keys.LEFT_SHIFT, g[0], g[1]);
        Score before = d.score();
        assertTrue(d.key(Keys.BACKSPACE));
        assertNull(d.chordAt(0, 0, 0));
        assertNull(d.chordAt(0, 0, 2 * Q));
        assertNotNull(d.chordAt(0, 0, Q));
        assertTrue(d.sel().isEmpty());
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(before, d.score());
    }

    // ================================================================== 剪贴板

    @Test
    void copyPasteChordAtMarkerRepeatedAppends() {
        Driver d = new Driver(UiFixtures.threeParts(), 640, 900);
        d.click(d.ui.side.partRow(1));
        d.mode(EditorMode.SELECT);
        d.clickHead(0, 0, 72);
        float[] e = d.head(0, 0, 76);
        d.clickWith(Keys.LEFT_CONTROL, e[0], e[1]);
        assertTrue(d.key(Keys.C, Keys.MOD_CONTROL));
        assertEquals("fifteen_key_ensemble.editor.ui.status.copied", d.ui.status.key());
        Score copied = d.score();
        assertSame(copied, d.score(), "复制不改谱");
        d.clickStaff(5 * W, 0, 4); // 空白处：取消选中、移动播放位置
        assertEquals(5 * W, d.ui.playPos);
        assertTrue(d.key(Keys.V, Keys.MOD_CONTROL));
        ChordEvent c = d.chordAt(1, 0, 5 * W);
        assertEquals(List.of(72, 76), midis(c));
        assertEquals(H, c.duration());
        assertEquals(Set.of(r(1, 0, 5 * W, 72), r(1, 0, 5 * W, 76)), d.sel(), "粘贴出的音成为选中");
        assertEquals(5 * W + H, d.ui.playPos, "播放位置移到粘贴的终点");
        assertTrue(d.key(Keys.V, Keys.MOD_CONTROL));
        assertEquals(List.of(72, 76), midis(d.chordAt(1, 0, 5 * W + H)));
        assertEquals(6 * W, d.ui.playPos, "再粘贴接在后面");
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertNull(d.chordAt(1, 0, 5 * W + H), "每次粘贴一个撤销步骤");
        assertNotNull(d.chordAt(1, 0, 5 * W));
    }

    @Test
    void cutThenPasteIntoAnotherPartClampsStaff() {
        Driver d = new Driver(UiFixtures.threeParts());
        d.click(d.ui.side.partRow(1));
        d.mode(EditorMode.SELECT);
        // 钢琴下谱表第 1 小节的和弦 C3 G3（全音符）
        d.clickHead(1, 0, 48);
        float[] g = d.head(1, 0, 55);
        d.clickWith(Keys.LEFT_CONTROL, g[0], g[1]);
        assertTrue(d.key(Keys.X, Keys.MOD_CONTROL));
        assertNull(ScoreQuery.eventStartingAt(d.score(), 1, 1, 0), "剪切删掉原来的音");
        assertTrue(d.sel().isEmpty());
        // 换到只有一行的旋律声部，剪贴板还在
        d.click(d.ui.side.partRow(0));
        d.clickStaff(9 * W, 0, 4);
        assertTrue(d.key(Keys.V, Keys.MOD_CONTROL));
        ChordEvent c = d.chordAt(0, 0, 9 * W);
        assertNotNull(c, "下谱表的音夹到唯一的一行");
        assertEquals(List.of(48, 55), midis(c));
        assertEquals(W, c.duration());
        assertEquals(Set.of(r(0, 0, 9 * W, 48), r(0, 0, 9 * W, 55)), d.sel());
        assertEquals(10 * W, d.ui.playPos);
    }

    @Test
    void clipboardMessages() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        assertTrue(d.key(Keys.V, Keys.MOD_CONTROL));
        assertEquals("fifteen_key_ensemble.editor.ui.status.clipboard_empty", d.ui.status.key());
        assertTrue(d.key(Keys.C, Keys.MOD_CONTROL));
        assertEquals("fifteen_key_ensemble.editor.ui.status.nothing_selected", d.ui.status.key());
    }

    // ================================================================== 播放位置

    @Test
    void homeKeyAndPositionText() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.clickHead(0, W + Q, 69);
        assertEquals("第 2 小节 第 2 拍", d.ui.positionText());
        assertEquals("第 2 小节 第 2 拍", d.ui.bottom.positionText);
        d.ui.setPlayPos(Q / 2);
        assertEquals("第 1 小节 第 1.5 拍", d.ui.positionText());
        d.ui.setPlayPos(2 * W + Q + Q / 4);
        assertEquals("第 3 小节 第 2.25 拍", d.ui.positionText());
        assertTrue(d.key(Keys.HOME));
        assertEquals(0, d.ui.playPos);
        assertEquals("第 1 小节 第 1 拍", d.ui.positionText());
    }

    @Test
    void playFromMarkerMarkerStaysAndRestartsThere() {
        Driver d = new Driver(UiFixtures.twinkle());
        d.clickHead(0, W + Q, 69);
        d.host.calls.clear();
        assertTrue(d.key(Keys.SPACE));
        assertEquals(List.of("on 0 69 100"), d.host.ons());
        d.advance(1200);
        float ph = d.ui.playback.playheadTick(d.clock.t);
        assertTrue(ph > W + Q + 100, "播放线在走");
        assertEquals(W + Q, d.ui.playPos, "标记不动");
        // ♩=120：1.2 秒内是 第 2 小节第 2 拍的 A4、第 3 拍的 G4；之前的 C C G G A 都不响
        assertEquals(List.of("on 0 69 100", "on 0 67 100"), d.host.ons());
        d.key(Keys.SPACE);
        assertEquals(W + Q, d.ui.playPos, "停止后标记不变");
        d.host.calls.clear();
        d.key(Keys.SPACE);
        assertEquals("on 0 69 100", d.host.ons().get(0), "再播还是从同一处开始");
    }

    @Test
    void markerSetInSelectModeAndEditsLeaveItAlone() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickStaff(3 * W + 2 * Q, 0, 9);
        assertEquals(3 * W + 2 * Q, d.ui.playPos);
        d.clickHead(0, 0, 60);
        d.key(Keys.UP);
        d.key(Keys.DELETE);
        assertEquals(3 * W + 2 * Q, d.ui.playPos, "编辑不动播放位置");
        d.mode(EditorMode.INSERT);
        d.clickStaff(W, 0, 4);
        assertEquals(3 * W + 2 * Q, d.ui.playPos);
    }

    @Test
    void markerClampedWhenScoreGetsShorter() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickStaff(11 * W + Q, 0, 4); // 最后一个画出的小节（8 小节 + 4 个空小节）
        assertEquals(11 * W + Q, d.ui.playPos);
        d.key(Keys.A, Keys.MOD_CONTROL);
        d.key(Keys.DELETE);
        assertEquals(0, d.score().endTick());
        assertEquals(3 * W, d.ui.playPos, "夹到现在最后一个画出的小节的开头");
        float[] m = d.ui.paper.markerGeometry();
        assertTrue(m[2] > m[1]);
    }

    @Test
    void markerDrawnAtPositionInEveryMode() {
        for (EditorMode mode : EditorMode.values()) {
            Driver d = new Driver(UiFixtures.twinkle()).mode(mode);
            d.ui.setPlayPos(W + Q);
            d.frame();
            float[] g = d.ui.paper.markerGeometry();
            float[] h = d.head(0, W + Q, 69);
            assertEquals(h[0], g[0], d.ui.paper.staffSpace(), mode + "：标记在那个音的位置");
            assertTrue(g[1] < h[1] && h[1] < g[2], mode.toString());
        }
    }

    // ================================================================== 插入模式：调刚放下的音

    @Test
    void nudgeJustPlacedNote() {
        Driver d = new Driver(EditorDefaults.blankScore());
        d.clickStaff(0, 0, 2); // G4
        assertTrue(d.key(Keys.UP));
        assertEquals(List.of(68), midis(d.chordAt(0, 0, 0)));
        assertTrue(d.key(Keys.UP, Keys.MOD_CONTROL));
        assertEquals(List.of(80), midis(d.chordAt(0, 0, 0)));
        assertTrue(d.key(Keys.DOWN));
        assertEquals(List.of(79), midis(d.chordAt(0, 0, 0)));
        assertEquals(r(0, 79), d.ui.lastPlaced);
        assertTrue(d.sel().isEmpty(), "调整也不选中");
        assertTrue(d.key(Keys.Z, Keys.MOD_CONTROL));
        assertEquals(List.of(80), midis(d.chordAt(0, 0, 0)), "每次调整一个撤销步骤");
        // 放下一个新音后调的是新音
        d.clickStaff(Q, 0, 4);
        d.key(Keys.DOWN);
        assertEquals(List.of(70), midis(d.chordAt(0, 0, Q)));
        assertEquals(List.of(80), midis(d.chordAt(0, 0, 0)));
        // 换模式后就没有"刚放下的音"
        d.mode(EditorMode.SELECT);
        d.mode(EditorMode.INSERT);
        assertNull(d.ui.lastPlaced);
        assertFalse(d.key(Keys.UP));
    }

    @Test
    void justPlacedNoteIsMarkedWhileAdjustable() {
        Driver d = new Driver(EditorDefaults.blankScore());
        assertNull(d.ui.paper.lastPlacedMark(), "还没放音时没有标记");
        d.clickStaff(0, 0, 2); // G4
        float[] m = d.ui.paper.lastPlacedMark();
        assertNotNull(m, "刚放下的音有标记");
        float[] h = d.head(0, 0, 67);
        assertTrue(m[0] < h[0] && h[0] < m[0] + m[2] && m[1] < h[1] && h[1] < m[1] + m[3], "标记围住那个符头");
        d.key(Keys.UP);
        float[] m2 = d.ui.paper.lastPlacedMark();
        float[] h2 = d.head(0, 0, 68);
        assertTrue(m2[1] < h2[1] && h2[1] < m2[1] + m2[3], "调音高后标记跟着走");
        // 放下新音：标记换到新音上
        d.clickStaff(Q, 0, 4);
        float[] h3 = d.head(0, Q, 71);
        float[] m3 = d.ui.paper.lastPlacedMark();
        assertTrue(m3[0] < h3[0] && h3[0] < m3[0] + m3[2], "标记换到新放下的音");
        // 撤销掉刚放下的音：不再可调，标记消失
        d.key(Keys.Z, Keys.MOD_CONTROL);
        assertNull(d.ui.lastPlaced);
        assertNull(d.ui.paper.lastPlacedMark());
        // 休止不算"刚放下的音"
        d.key(Keys.KEY_0);
        d.clickStaff(H, 0, 4);
        assertNull(d.ui.paper.lastPlacedMark());
        d.key(Keys.KEY_0);
        d.clickStaff(W, 0, 4);
        assertNotNull(d.ui.paper.lastPlacedMark());
        // 换模式后消失
        d.mode(EditorMode.SELECT);
        assertNull(d.ui.paper.lastPlacedMark());
        d.mode(EditorMode.INSERT);
        assertNull(d.ui.paper.lastPlacedMark());
    }

    // ================================================================== 外壳报告的修饰键

    @Test
    void shellReportedModifiersWinOverKeyTracking() {
        Driver d = new Driver(UiFixtures.twinkle()).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        float[] b = d.head(0, Q, 60), c = d.head(0, 2 * Q, 67);
        // 外壳说 Ctrl 按着（没有任何按键事件）：加选
        d.host.held = Keys.MOD_CONTROL;
        d.click(b[0], b[1]);
        assertEquals(Set.of(r(0, 60), r(Q, 60)), d.sel());
        d.host.held = Keys.MOD_SHIFT;
        d.click(c[0], c[1]);
        assertEquals(Set.of(r(0, 60), r(Q, 60), r(2 * Q, 67)), d.sel());
        // 按键事件记下 Ctrl 按着、但外壳说此刻没按（例如松开事件丢了）：以外壳为准，普通单击
        d.ui.keyPressed(Keys.LEFT_CONTROL, 0, Keys.MOD_CONTROL);
        d.host.held = 0;
        d.click(b[0], b[1]);
        assertEquals(Set.of(r(Q, 60)), d.sel());
        // 框选时按着 Shift = 加到原选中里
        d.host.held = Keys.MOD_SHIFT;
        float[] e = d.head(0, W, 69), f = d.head(0, W + Q, 69);
        d.drag(e[0] - 3, e[1] - 12, f[0] + 3, f[1] + 12);
        assertEquals(Set.of(r(Q, 60), r(W, 69), r(W + Q, 69)), d.sel());
    }

    // ================================================================== 命令移动播放位置时滚动

    @Test
    void pasteScrollsMarkerIntoView() {
        Driver d = new Driver(UiFixtures.longScore(40)).mode(EditorMode.SELECT);
        d.clickHead(0, 0, 60);
        assertTrue(d.key(Keys.C, Keys.MOD_CONTROL));
        // 播放位置在很后面、谱面还在顶部：标记不在视野里
        d.ui.setPlayPos(38 * W);
        d.frame();
        assertEquals(0f, d.ui.paper.scroll());
        UiRect pr = d.ui.paper.rect;
        assertTrue(d.ui.paper.markerGeometry()[1] > pr.bottom(), "前提：标记在视野下方");
        assertTrue(d.key(Keys.V, Keys.MOD_CONTROL));
        float[] g = d.ui.paper.markerGeometry();
        assertTrue(d.ui.paper.scroll() > 0, "粘贴后谱面滚动了");
        assertTrue(g[1] >= pr.y() && g[2] <= pr.bottom(), "粘贴后标记在视野里");
        // Home 也滚回去
        assertTrue(d.key(Keys.HOME));
        g = d.ui.paper.markerGeometry();
        assertTrue(g[1] >= pr.y() && g[2] <= pr.bottom(), "Home 后标记在视野里");
    }

    // ================================================================== 小窗口

    @Test
    void modeControlFitsSmallWindows() {
        for (float widen : new float[]{1f, 1.3f, 2f}) {
            Driver d = new Driver(UiFixtures.threeParts(), 427, 240);
            d.resize(427, 240, widen);
            for (Button b : d.ui.toolbar.modes) {
                assertTrue(b.rect.inside(d.ui.toolbar.rect), "×" + widen);
                assertTrue(d.canvas.textWidth(b.label) <= b.rect.w() - 2, "×" + widen + " 文字放得下：" + b.label);
            }
            assertTrue(d.ui.bottom.positionRect.inside(d.ui.bottom.rect));
            assertFalse(d.ui.bottom.positionRect.overlaps(d.ui.bottom.statusRect));
            assertEquals(0, d.canvas.outOfWindow);
        }
        Driver wide = new Driver(UiFixtures.twinkle(), 427, 240);
        wide.resize(427, 240, 4f);
        assertTrue(wide.ui.toolbar.shortModeLabels, "很挤时换短名");
        Driver big = new Driver(UiFixtures.twinkle(), 960, 540);
        assertFalse(big.ui.toolbar.shortModeLabels);
        assertEquals("浏览", big.ui.toolbar.modeButton(EditorMode.VIEW).label);
    }
}
