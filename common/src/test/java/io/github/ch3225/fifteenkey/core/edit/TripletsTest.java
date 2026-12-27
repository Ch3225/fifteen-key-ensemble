package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.edit.Triplets.Slot;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static org.junit.jupiter.api.Assertions.*;

class TripletsTest {
    private static final Score EMPTY = score(treble());

    private static Score put(Score s, Slot slot, int midi) {
        return ok(ScoreOps.putTripletNote(s, 0, 0, slot, midi, null, 100));
    }

    private static List<Slot> slots(Score s, int measure, NotatedValue v, boolean on) {
        return Triplets.slots(s.timeSigs(), measure, events(s, 0, 0), v, on);
    }

    private static Slot slot(Score s, int tick, NotatedValue v, boolean on) {
        return slots(s, s.timeSigs().measureAt(tick), v, on).stream().filter(x -> x.tick() == tick).findFirst().orElseThrow();
    }

    /** "起点+时长:音高"；休止写 r，三连音里的加 *。 */
    private static String text(Score s) {
        return events(s, 0, 0).stream().map(e -> e.tick() + "+" + e.duration() + ":" + (e instanceof ChordEvent c
                ? c.pitches().stream().map(p -> "" + p.midi()).collect(Collectors.joining(",")) : "r") + (e.tuplet() != null ? "*" : ""))
                .collect(Collectors.joining(" "));
    }

    @Test
    void groupIsCompletedWithRests() {
        Score s = put(EMPTY, slot(EMPTY, 640, E, true), 60);
        assertEquals("480+160:r* 640+160:60* 800+160:r*", text(s));
        assertEquals(E, events(s, 0, 0).get(1).notated());
        s = put(s, slot(s, 480, E, true), 62);
        s = put(s, slot(s, 800, E, false), 64); // 组里已有八分：不开开关也能接着放
        assertEquals("480+160:62* 640+160:60* 800+160:64*", text(s));
        s = put(s, slot(s, 800, E, false), 67);
        assertEquals("480+160:62* 640+160:60* 800+160:64,67*", text(s));
        assertSame(s, ScoreOps.putTripletNote(s, 0, 0, slot(s, 800, E, true), 67, null, 100));
        assertEquals(1, events(s, 0, 0).stream().map(Event::tuplet).distinct().count());
    }

    @Test
    void noteOnTheBeatBecomesTheFirstOfTheGroup() {
        Score s = score(treble(c(0, 480, 60), c(480, 480, 62)));
        assertEquals("0+160:60* 160+160:65* 320+160:r* 480+480:62", text(put(s, slot(s, 160, E, true), 65)));
        assertEquals("0+160:65* 160+160:r* 320+160:r* 480+480:62", text(put(s, slot(s, 0, E, true), 65)));
        assertEquals("0+160:60* 160+160:r* 320+160:r* 480+480:62",
                text(ok(ScoreOps.putTripletRest(s, 0, 0, slot(s, 320, E, true)))));
    }

    @Test
    void deletingKeepsTheGroupUntilItIsEmpty() {
        Score s = put(put(EMPTY, slot(EMPTY, 0, E, true), 60), slot(EMPTY, 320, E, true), 64);
        s = ok(ScoreOps.removeNote(s, new NoteRef(0, 0, 0, 60)));
        assertEquals("0+160:r* 160+160:r* 320+160:64*", text(s));
        assertEquals("", text(ok(ScoreOps.removeNote(s, new NoteRef(0, 0, 320, 64)))));
        assertEquals("", text(ok(ScoreOps.putTripletRest(s, 0, 0, slot(s, 320, E, false)))));
    }

    @Test
    void ordinaryNoteReplacesTheWholeGroup() {
        Score s = put(score(treble(c(480, 480, 72))), slot(EMPTY, 160, E, true), 60);
        assertEquals("0+240:50 480+480:72", text(ok(ScoreOps.putNote(s, 0, 0, 0, E, 50, null, 100))));
        assertKey(ScoreOps.ERR_IN_TRIPLET, () -> ScoreOps.setDuration(s, new EventRef(0, 0, 160), Q));
        assertEquals("0+160:r* 160+160:60* 320+160:r* 480+960:72", text(ok(ScoreOps.setDuration(s, new EventRef(0, 0, 480), H))));
    }

    @Test
    void differentLengthsInOneGroup() {
        Score s = put(EMPTY, slot(EMPTY, 0, E, true), 60);
        Slot two = slot(s, 160 * 2, S16, true); // 八分的组里放十六分
        s = put(s, two, 62);
        assertEquals("0+160:60* 160+160:r* 320+80:62* 400+80:r*", text(s));
        assertTrue(slots(s, 0, Q, false).isEmpty());
    }

    @Test
    void slotsFillTheMeasure() {
        assertEquals(12, slots(EMPTY, 0, E, true).size());
        assertEquals(6, slots(EMPTY, 1, Q, true).size());
        assertEquals(3, slots(EMPTY, 0, H, true).size());
        assertTrue(slots(EMPTY, 0, W, true).isEmpty(), "全音符三连音不支持");
        assertTrue(slots(EMPTY, 0, DQ, true).isEmpty(), "附点不行");
        assertTrue(slots(EMPTY, 0, E, false).isEmpty(), "开关没开、也没有现成的组");
        Score three = ScoreOps.setTimeSignature(EMPTY, 3, 4);
        List<Slot> q = slots(three, 1, Q, true); // 3/4：前两拍一组，剩下一拍靠小节末尾
        assertEquals(List.of(1440, 1760, 2080, 2560), q.stream().map(Slot::tick).toList());
        assertEquals(new Slot(1920, 2880, 2560, Q), q.get(3));
        assertTrue(slots(three, 0, H, true).isEmpty(), "比小节还长");
        Score pickup = ScoreOps.setPickup(EMPTY, 480);
        assertEquals(List.of(0, 160, 320), slots(pickup, 0, E, true).stream().map(Slot::tick).toList());
        assertTrue(slots(pickup, 0, Q, true).isEmpty());
        assertEquals(480, slots(pickup, 1, E, true).get(0).start());
    }

    @Test
    void copyAndPasteKeepTriplets() {
        Score s = put(put(EMPTY, slot(EMPTY, 160, E, true), 60), slot(EMPTY, 320, E, true), 62);
        GroupOps.Clip clip = GroupOps.copy(s, List.of(new NoteRef(0, 0, 320, 62)));
        assertEquals(480, clip.length(), "整组");
        GroupOps.Pasted p = GroupOps.paste(s, 0, 960, clip);
        assertEquals("0+160:r* 160+160:60* 320+160:62* 960+160:r* 1120+160:r* 1280+160:62*", text(ok(p.score())));
        assertEquals(List.of(new NoteRef(0, 0, 1280, 62)), p.refs());
        assertEquals(1440, p.endTick());
        assertNotEquals(events(p.score(), 0, 0).get(0).tuplet(), events(p.score(), 0, 0).get(3).tuplet(), "两组各有编号");
        p = GroupOps.paste(s, 0, 0, clip); // 贴在原来的组上：换掉，不混在一起
        assertEquals("0+160:r* 160+160:r* 320+160:62*", text(ok(p.score())));
        assertKey(ScoreOps.ERR_TRIPLET_CROSSES_BAR, () -> GroupOps.paste(s, 0, BAR - 240, clip));
    }

    @Test
    void barLinesNeverCutATriplet() {
        Score s = put(EMPTY, slot(EMPTY, 960, Q, true), 60); // 后两拍一组
        assertKey(ScoreOps.ERR_TRIPLET_CROSSES_BAR, () -> ScoreOps.setTimeSignature(s, 3, 4));
        assertEquals(TimeSigMap.COMMON, s.timeSigs());
        ok(ScoreOps.setTimeSignature(put(EMPTY, slot(EMPTY, 960, E, true), 60), 3, 4));
    }
}
