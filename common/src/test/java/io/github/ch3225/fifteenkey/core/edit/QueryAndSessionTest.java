package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static org.junit.jupiter.api.Assertions.*;

/** ScoreQuery 与 EditSession。 */
class QueryAndSessionTest {

    @Test
    void queries() {
        Part g = part(StaffType.GRAND, voice(1, c(0, 480, 48)), voice(0, c(0, 960, 60, 64), RestEvent.of(960, 480)),
                voice(0, c(0, 480, 72)));
        Score s = ok(score(g));
        assertEquals(1, ScoreQuery.voiceOfStaff(g, 0));
        assertEquals(0, ScoreQuery.voiceOfStaff(g, 1));
        assertEquals(-1, ScoreQuery.voiceOfStaff(g, 2));
        assertEquals(c(0, 960, 60, 64), ScoreQuery.eventAt(s, 0, 1, 0));
        assertEquals(c(0, 960, 60, 64), ScoreQuery.eventAt(s, 0, 1, 959));
        assertEquals(RestEvent.of(960, 480), ScoreQuery.eventAt(s, 0, 1, 960));
        assertNull(ScoreQuery.eventAt(s, 0, 1, 1440));
        assertNull(ScoreQuery.eventAt(s, 0, 9, 0));
        assertNull(ScoreQuery.eventAt(s, 3, 0, 0));
        assertEquals(c(0, 960, 60, 64), ScoreQuery.eventStartingAt(s, 0, 1, 0));
        assertNull(ScoreQuery.eventStartingAt(s, 0, 1, 1));
        assertNull(ScoreQuery.eventStartingAt(s, -1, 0, 0));
        assertTrue(ScoreQuery.find(s, new NoteRef(0, 1, 0, 64)));
        assertFalse(ScoreQuery.find(s, new NoteRef(0, 1, 0, 65)));
        assertFalse(ScoreQuery.find(s, new NoteRef(0, 1, 960, 64)));
        assertFalse(ScoreQuery.find(s, new NoteRef(0, 5, 0, 64)));
        assertEquals(4, ScoreQuery.noteCount(g));
        assertEquals(0, ScoreQuery.noteCount(EditorDefaults.emptyPart("x")));
        assertFalse(ScoreQuery.staffIsEmpty(g, 0));
        assertFalse(ScoreQuery.staffIsEmpty(g, 1));
        assertTrue(ScoreQuery.staffIsEmpty(part(StaffType.GRAND, voice(0, c(0, 1, 60)), voice(1)), 1));
        assertEquals(1440, ScoreQuery.lastTick(s));
        assertEquals(0, ScoreQuery.lastTick(EditorDefaults.blankScore()));
    }

    @Test
    void sessionUndoRedoDirty() {
        Score blank = EditorDefaults.blankScore();
        EditSession es = new EditSession(blank);
        assertFalse(es.isDirty());
        assertFalse(es.canUndo());
        assertFalse(es.canRedo());
        assertFalse(es.undo());
        assertFalse(es.redo());

        assertTrue(es.apply(s -> ScoreOps.putNote(s, 0, 0, 0, Q, 60, null, 100)));
        Score one = es.score();
        assertTrue(es.isDirty());
        assertTrue(es.canUndo());
        assertTrue(es.apply(s -> ScoreOps.putNote(s, 0, 0, 480, Q, 62, null, 100)));
        Score two = es.score();

        assertFalse(es.apply(s -> s), "identity op");
        assertFalse(es.apply(s -> ScoreOps.putNote(s, 0, 0, 0, Q, 60, null, 100)), "no-op edit");
        assertFalse(es.apply(s -> io.github.ch3225.fifteenkey.core.score.ScoreCodec.decode(
                io.github.ch3225.fifteenkey.core.score.ScoreCodec.encode(s))), "equal but different object");
        assertSame(two, es.score());

        assertTrue(es.undo());
        assertSame(one, es.score());
        assertTrue(es.canRedo());
        assertTrue(es.undo());
        assertSame(blank, es.score());
        assertFalse(es.isDirty(), "back at saved version");
        assertTrue(es.redo());
        assertTrue(es.redo());
        assertSame(two, es.score());
        assertFalse(es.canRedo());

        es.markSaved();
        assertFalse(es.isDirty());
        es.undo();
        assertTrue(es.isDirty());
        // 新操作清空重做栈
        assertTrue(es.apply(s -> ScoreOps.setTitle(s, "x")));
        assertFalse(es.canRedo());
        assertTrue(es.isDirty());
        // 改回与已保存版本相等的内容 → 不算改过
        es.undo();
        es.redo();
        es.apply(s -> ScoreOps.setTitle(s, ""));
        es.apply(s -> ScoreOps.putNote(s, 0, 0, 480, Q, 62, null, 100));
        assertEquals(two, es.score());
        assertFalse(es.isDirty());
    }

    @Test
    void sessionExceptionLeavesStateUnchanged() {
        EditSession es = new EditSession(EditorDefaults.blankScore());
        es.apply(s -> ScoreOps.putNote(s, 0, 0, 0, Q, 60, null, 100));
        Score before = es.score();
        assertThrows(EditException.class, () -> es.apply(s -> ScoreOps.removePart(s, 0)));
        assertSame(before, es.score());
        assertTrue(es.canUndo());
        assertFalse(es.canRedo());
        assertThrows(NullPointerException.class, () -> es.apply(s -> null));
        assertSame(before, es.score());
    }

    @Test
    void sessionHistoryBounded() {
        Score blank = EditorDefaults.blankScore();
        EditSession es = new EditSession(blank);
        int n = EditSession.HISTORY_LIMIT + 50;
        for (int i = 0; i < n; i++) {
            int t = i * 480;
            es.apply(s -> ScoreOps.putNote(s, 0, 0, t, Q, 60, null, 100));
        }
        int undos = 0;
        while (es.undo()) undos++;
        assertEquals(EditSession.HISTORY_LIMIT, undos);
        assertEquals(50, events(es.score(), 0, 0).size());
        assertTrue(es.isDirty(), "oldest history dropped; cannot get back to saved");
        int redos = 0;
        while (es.redo()) redos++;
        assertEquals(EditSession.HISTORY_LIMIT, redos);
        assertEquals(n, events(es.score(), 0, 0).size());
        // redo 后再 undo 仍受上限约束
        undos = 0;
        while (es.undo()) undos++;
        assertEquals(EditSession.HISTORY_LIMIT, undos);
        assertEquals(List.of(), es.score().validate());
    }
}
