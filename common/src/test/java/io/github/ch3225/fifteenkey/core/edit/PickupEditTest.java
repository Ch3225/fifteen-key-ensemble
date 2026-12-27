package io.github.ch3225.fifteenkey.core.edit;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.DynamicMark;
import io.github.ch3225.fifteenkey.core.score.Dynamic;
import io.github.ch3225.fifteenkey.core.score.Hairpin;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 设置 / 修改弱起小节：事件保持相对第一个整小节的音乐位置，不合法时拒绝，可撤销。 */
class PickupEditTest {
    private static final int Q = 480;

    private static Score base() {
        return ok(score(treble(c(0, BAR, 60), c(BAR, Q, 62))));
    }

    @Test
    void setPickupShiftsEverythingByTheDelta() {
        Score s = base();
        Score r = ok(ScoreOps.setPickup(s, Q));
        assertEquals(Q, r.pickupTicks());
        assertEquals(List.of(Q, BAR + Q), List.of(events(r, 0, 0).get(0).tick(), events(r, 0, 0).get(1).tick()));
        assertEquals(BAR, events(r, 0, 0).get(0).duration());
        // 原乐谱不受影响
        assertEquals(0, s.pickupTicks());
        assertEquals(0, events(s, 0, 0).get(0).tick());
    }

    @Test
    void changingAndRemovingPickupRestoresTheOriginal() {
        Score s = base();
        Score a = ScoreOps.setPickup(s, Q);
        Score b = ok(ScoreOps.setPickup(a, 3 * Q));
        assertEquals(3 * Q, b.pickupTicks());
        assertEquals(3 * Q, events(b, 0, 0).get(0).tick());
        Score c = ok(ScoreOps.setPickup(b, Q));
        assertEquals(a, c);
        assertEquals(s, ScoreOps.setPickup(c, 0));
        // 同值：返回原对象
        assertSame(a, ScoreOps.setPickup(a, Q));
        assertSame(s, ScoreOps.setPickup(s, 0));
    }

    @Test
    void tempoKeyAndMarksShiftWithTheMusicButInitialValuesStayAtZero() {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(voice(0, c(0, BAR, 60), c(BAR, BAR, 62))),
                List.of(new DynamicMark(0, Dynamic.values()[3]), new DynamicMark(BAR, Dynamic.values()[5])),
                List.of(new Hairpin(Q, 2 * Q, true)));
        Score s = new Score(new ScoreMeta("t", "", 3),
                TempoMap.builder().point(0, 10000).point(BAR, 8000).build(), TimeSigMap.COMMON,
                new KeySigMap(List.of(new KeySigMap.Change(0, 2), new KeySigMap.Change(BAR, -1))), List.of(p));
        assertEquals(List.of(), s.validate());
        Score r = ok(ScoreOps.setPickup(s, Q));
        // 初始速度 / 调号仍在 tick 0（弱起里也是它们），后面的变化跟着音乐后移
        assertEquals(10000, r.tempo().bpmAt(0) * 100, 1e-6);
        assertEquals(10000, r.tempo().bpmAt(BAR + Q - 1) * 100, 1e-6);
        assertEquals(8000, r.tempo().bpmAt(BAR + Q) * 100, 1e-6);
        assertEquals(2, r.keySigs().fifthsAt(0));
        assertEquals(2, r.keySigs().fifthsAt(BAR + Q - 1));
        assertEquals(-1, r.keySigs().fifthsAt(BAR + Q));
        Part rp = r.parts().get(0);
        assertEquals(List.of(Q, BAR + Q), List.of(rp.dynamics().get(0).tick(), rp.dynamics().get(1).tick()));
        assertEquals(new Hairpin(2 * Q, 3 * Q, true), rp.hairpins().get(0));
        // 再还原
        assertEquals(s, ScoreOps.setPickup(r, 0));
    }

    @Test
    void refusesWhenANoteWouldGoBeforeTickZero() {
        Score withPickup = ScoreOps.setPickup(base(), Q); // 音符从 tick 480 起
        // 在弱起里放了音（tick 0）之后，不能再缩短弱起
        Score withNote = ScoreOps.putNote(withPickup, 0, 0, 0, EditTesting.Q, 59, null, 90);
        assertEquals(List.of(), withNote.validate());
        assertKey(ScoreOps.ERR_PICKUP_NOTES_BEFORE_START, () -> ScoreOps.setPickup(withNote, 0));
        // 乐谱没变（纯函数），仍可编辑
        assertEquals(Q, withNote.pickupTicks());
        assertEquals(2 * Q, ScoreOps.setPickup(withNote, 2 * Q).pickupTicks());
        // 缩短半拍也一样（最早的音在 tick 0）
        assertKey(ScoreOps.ERR_PICKUP_NOTES_BEFORE_START, () -> ScoreOps.setPickup(withNote, Q / 2));
    }

    @Test
    void rejectsPickupNotShorterThanTheBar() {
        Score s = base();
        assertKey(ScoreOps.ERR_PICKUP_INVALID, () -> ScoreOps.setPickup(s, -1));
        assertKey(ScoreOps.ERR_PICKUP_INVALID, () -> ScoreOps.setPickup(s, BAR));
        assertKey(ScoreOps.ERR_PICKUP_INVALID, () -> ScoreOps.setPickup(s, BAR + Q));
        assertEquals(BAR - 1, ok(ScoreOps.setPickup(s, BAR - 1)).pickupTicks());
        // 3/4 的整小节是 1440：1440 不行
        Score three = ScoreOps.setTimeSignature(s, 3, 4);
        assertKey(ScoreOps.ERR_PICKUP_INVALID, () -> ScoreOps.setPickup(three, 3 * Q));
        assertEquals(3 * Q - 1, ScoreOps.setPickup(three, 3 * Q - 1).pickupTicks());
    }

    @Test
    void timeSignatureChangeKeepsPickupButMustStayShorter() {
        Score s = ScoreOps.setPickup(base(), 2 * Q);
        Score t = ok(ScoreOps.setTimeSignature(s, 3, 4));
        assertEquals(2 * Q, t.pickupTicks());
        assertEquals(3, t.timeSigs().changes().get(0).num());
        // 2/4 的一小节 = 960 = 弱起 → 拒绝；弱起不变
        assertKey(ScoreOps.ERR_PICKUP_INVALID, () -> ScoreOps.setTimeSignature(s, 2, 4));
        assertEquals(2 * Q, s.pickupTicks());
        // 同拍号：不变
        assertSame(s, ScoreOps.setTimeSignature(s, 4, 4));
    }

    @Test
    void otherEditsKeepThePickup() {
        Score s = ScoreOps.setPickup(base(), Q);
        assertEquals(Q, ScoreOps.setKey(s, 3).pickupTicks());
        assertEquals(Q, ScoreOps.setTempo(s, 9000).pickupTicks());
        assertEquals(Q, ScoreOps.setTitle(s, "x").pickupTicks());
        assertEquals(Q, ScoreOps.putNote(s, 0, 0, 3 * BAR, EditTesting.Q, 64, null, 90).pickupTicks());
        assertEquals(Q, ScoreOps.addPart(s, 1, treble(c(Q, Q, 60))).pickupTicks());
    }

    @Test
    void undoRedoThroughTheSession() {
        EditSession session = new EditSession(base());
        Score original = session.score();
        assertTrue(session.apply(sc -> ScoreOps.setPickup(sc, Q)));
        assertEquals(Q, session.score().pickupTicks());
        assertTrue(session.isDirty());
        assertFalse(session.apply(sc -> ScoreOps.setPickup(sc, Q)), "same value is not an edit");
        assertTrue(session.undo());
        assertEquals(original, session.score());
        assertFalse(session.isDirty());
        assertTrue(session.redo());
        assertEquals(Q, session.score().pickupTicks());
        // 被拒绝的修改不改变会话
        session.apply(sc -> ScoreOps.putNote(sc, 0, 0, 0, EditTesting.Q, 59, null, 90));
        Score before = session.score();
        assertKey(ScoreOps.ERR_PICKUP_NOTES_BEFORE_START, () -> session.apply(sc -> ScoreOps.setPickup(sc, 0)));
        assertSame(before, session.score());
    }

    @Test
    void queryHelpersFollowThePickup() {
        Score s = ScoreOps.setPickup(base(), Q);
        assertEquals(Q, s.timeSigs().measureStartTick(1));
        assertEquals(1, s.timeSigs().measureAt(events(s, 0, 0).get(0).tick()));
        assertNotNull(ScoreQuery.eventStartingAt(s, 0, 0, Q));
        assertNull(ScoreQuery.eventStartingAt(s, 0, 0, 0));
        assertEquals(BAR + 2 * Q, ScoreQuery.lastTick(s));
    }
}
