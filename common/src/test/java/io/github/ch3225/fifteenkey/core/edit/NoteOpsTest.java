package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.notate.Element;
import io.github.ch3225.fifteenkey.core.notate.NotatedMeasure;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static io.github.ch3225.fifteenkey.core.edit.ScoreOps.*;
import static org.junit.jupiter.api.Assertions.*;

/** putNote / putRest / removeNote / removeEvent / setDuration。 */
class NoteOpsTest {

    @Test
    void putNoteIntoBlankScoreAtLateTick() {
        Score blank = EditorDefaults.blankScore();
        int tick = 37 * BAR + 480;
        Score s = ok(putNote(blank, 0, 0, tick, Q, 67, null, 90));
        List<Event> ev = events(s, 0, 0);
        assertEquals(1, ev.size());
        ChordEvent e = (ChordEvent) ev.get(0);
        assertEquals(tick, e.tick());
        assertEquals(480, e.duration());
        assertEquals(90, e.velocity());
        assertEquals(List.of(new NotePitch(67, null, false, null)), e.pitches());
        assertNull(e.notated());
        assertNull(e.tuplet());
        assertEquals(tick + 480, ScoreQuery.lastTick(s));
        assertTrue(events(blank, 0, 0).isEmpty(), "input unchanged");
    }

    @Test
    void chordBuilding() {
        Score s = score(treble());
        s = ok(putNote(s, 0, 0, 0, Q, 64, null, 100));
        s = ok(putNote(s, 0, 0, 0, Q, 60, null, 50));
        s = ok(putNote(s, 0, 0, 0, Q, 62, new Spelling(1, 0), 50));
        List<Event> ev = events(s, 0, 0);
        assertEquals(1, ev.size());
        assertEquals(List.of(60, 62, 64), midis(ev.get(0)));
        assertEquals(100, ((ChordEvent) ev.get(0)).velocity(), "chord keeps its velocity");
        assertEquals(new Spelling(1, 0), ((ChordEvent) ev.get(0)).pitches().get(1).spelling());
        assertSame(s, putNote(s, 0, 0, 0, Q, 62, null, 70), "same pitch again changes nothing");
    }

    @Test
    void chordKeepsNotatedHintOfExistingEvent() {
        NotatedValue hint = new NotatedValue(NotatedValue.QUARTER, 0);
        ChordEvent h = new ChordEvent(0, 480, List.of(NotePitch.of(60)), 100, null, hint);
        Score r = ok(putNote(ok(score(treble(h))), 0, 0, 0, Q, 64, null, 100));
        assertEquals(List.of(60, 64), midis(events(r, 0, 0).get(0)));
        assertEquals(hint, events(r, 0, 0).get(0).notated());
    }

    @Test
    void tupletEventIsOverwrittenNotJoined() {
        // 三连音八分时长 160 不是任何 NotatedValue 的名义时长，所以只能被覆盖
        ChordEvent t = new ChordEvent(0, 160, List.of(NotePitch.of(60)), 100, new Tuplet(3, 2, 0),
                new NotatedValue(NotatedValue.EIGHTH, 0));
        ChordEvent t2 = new ChordEvent(160, 160, List.of(NotePitch.of(62)), 100, new Tuplet(3, 2, 0),
                new NotatedValue(NotatedValue.EIGHTH, 0));
        Score s = ok(score(treble(t, t2)));
        Score r = ok(putNote(s, 0, 0, 0, E, 64, null, 100)); // 碰到一组连音的任何一部分，整组换掉
        assertEquals(List.of(c(0, 240, 64)), events(r, 0, 0));
        Score r2 = ok(putNote(s, 0, 0, 240, E, 64, null, 100));
        assertEquals(List.of(c(240, 240, 64)), events(r2, 0, 0));
    }

    @Test
    void sameStartDifferentDurationOverwrites() {
        Score s = score(treble(c(0, 480, 60, 64)));
        Score r = ok(putNote(s, 0, 0, 0, H, 67, null, 100));
        assertEquals(List.of(c(0, 960, 67)), events(r, 0, 0));
    }

    @Test
    void earlierNoteIsShortened() {
        Score s = score(treble(c(0, 960, 60)));
        Score r = ok(putNote(s, 0, 0, 480, Q, 62, null, 100));
        assertEquals(List.of(c(0, 480, 60), c(480, 480, 62)), events(r, 0, 0));
    }

    @Test
    void earlierNoteSpanningWholeRangeIsCutAtStart() {
        Score s = score(treble(c(0, BAR, 60)));
        Score r = ok(putNote(s, 0, 0, 480, Q, 62, null, 100));
        // 覆盖规则：截短到新音起点，原音尾部不保留
        assertEquals(List.of(c(0, 480, 60), c(480, 480, 62)), events(r, 0, 0));
    }

    @Test
    void innerNotesRemovedAndFollowingKept() {
        Score s = score(treble(c(0, 480, 60), c(480, 240, 62), c(720, 240, 64), c(960, 240, 65), c(1200, 240, 67)));
        Score r = ok(putNote(s, 0, 0, 240, H, 72, null, 100)); // [240, 1200)
        assertEquals(List.of(c(0, 240, 60), c(240, 960, 72), c(1200, 240, 67)), events(r, 0, 0));
    }

    @Test
    void longerFollowingNoteRemovedEntirely() {
        Score s = score(treble(c(0, 480, 60), c(480, BAR, 62), c(2400, 480, 64)));
        Score r = ok(putNote(s, 0, 0, 0, H, 67, null, 100)); // [0, 960)
        assertEquals(List.of(c(0, 960, 67), c(2400, 480, 64)), events(r, 0, 0));
    }

    @Test
    void noteAdjacentEventsUntouched() {
        Score s = score(treble(c(0, 480, 60), c(960, 480, 64)));
        Score r = ok(putNote(s, 0, 0, 480, Q, 62, null, 100));
        assertEquals(List.of(c(0, 480, 60), c(480, 480, 62), c(960, 480, 64)), events(r, 0, 0));
    }

    @Test
    void shortenedEventLosesHintsAndRestIsOverwritten() {
        ChordEvent hinted = new ChordEvent(0, 960, List.of(NotePitch.of(60)), 100, null, new NotatedValue(NotatedValue.HALF, 0));
        RestEvent rest = new RestEvent(960, 480, null, new NotatedValue(NotatedValue.QUARTER, 0));
        Score s = ok(score(treble(hinted, rest)));
        Score r = ok(putNote(s, 0, 0, 480, H, 62, null, 100)); // [480, 1440)
        assertEquals(List.of(c(0, 480, 60), c(480, 960, 62)), events(r, 0, 0));
    }

    @Test
    void danglingTiesAreRemoved() {
        Score s = ok(score(treble(tied(0, 480, 60), c(480, 480, 60, 64))));
        Score r = ok(putNote(s, 0, 0, 480, H, 67, null, 100)); // 时长不同 → 后继被覆盖
        assertFalse(tieOf(r, 0, 60));
        // 加和弦音不影响延音线
        Score r3 = ok(putNote(s, 0, 0, 0, Q, 55, null, 100));
        assertTrue(tieOf(r3, 0, 60));
        Score r4 = ok(putNote(s, 0, 0, 480, Q, 67, null, 100 - 1));
        assertEquals(List.of(60, 64, 67), midis(events(r4, 0, 0).get(1)));
        assertTrue(tieOf(r4, 0, 60));
    }

    @Test
    void noteAcrossBarlineIsOneEventAndNotatedAsTiedPieces() {
        Score s = ok(putNote(score(treble()), 0, 0, 1440, H, 72, null, 100)); // 1440..2400 跨第 1 条小节线
        assertEquals(List.of(c(1440, 960, 72)), events(s, 0, 0));
        NotatedPart np = Notator.notate(s, 0, 1);
        List<Element> pieces = new ArrayList<>();
        for (NotatedMeasure m : np.measures()) {
            for (Element e : m.staves().get(0).voices().get(0).elements()) {
                if (e.sourceEvent() == 0) pieces.add(e);
            }
        }
        assertEquals(2, pieces.size());
        assertEquals(1440, pieces.get(0).tick());
        assertEquals(480, pieces.get(0).duration());
        assertEquals(BAR, pieces.get(1).tick());
        assertEquals(480, pieces.get(1).duration());
        assertTrue(pieces.get(0).heads().get(0).tieToNext());
        assertTrue(pieces.get(1).heads().get(0).tieFromPrev());
    }

    @Test
    void putNoteUsesFirstVoiceOfStaffAndCreatesMissingVoice() {
        Score s = ok(score(part(StaffType.GRAND, voice(0, c(0, 480, 72)), voice(0, c(0, 960, 60)))));
        Score r = ok(putNote(s, 0, 0, 480, Q, 74, null, 100));
        assertEquals(List.of(c(0, 480, 72), c(480, 480, 74)), events(r, 0, 0));
        assertEquals(List.of(c(0, 960, 60)), events(r, 0, 1), "extra voice untouched");
        Score r2 = ok(putNote(r, 0, 1, 0, H, 48, null, 100));
        assertEquals(3, r2.parts().get(0).voices().size());
        assertEquals(1, r2.parts().get(0).voices().get(2).staff());
        assertEquals(List.of(c(0, 960, 48)), events(r2, 0, 2));
        assertEquals(2, ScoreQuery.voiceOfStaff(r2.parts().get(0), 1));
    }

    @Test
    void spellingIsStoredAsGiven() {
        Spelling dFlat = new Spelling(1, -1);
        Score r = ok(putNote(score(treble()), 0, 0, 0, Q, 61, dFlat, 100));
        assertEquals(dFlat, ((ChordEvent) events(r, 0, 0).get(0)).pitches().get(0).spelling());
    }

    @Test
    void putNoteArgumentValidation() {
        Score s = score(treble());
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> putNote(s, 0, 0, 0, Q, -1, null, 100));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> putNote(s, 0, 0, 0, Q, 128, null, 100));
        assertKey(ERR_TICK_OUT_OF_RANGE, () -> putNote(s, 0, 0, -1, Q, 60, null, 100));
        assertKey(ERR_TICK_OUT_OF_RANGE, () -> putNote(s, 0, 0, Integer.MAX_VALUE - 100, Q, 60, null, 100));
        assertKey(ERR_VELOCITY_OUT_OF_RANGE, () -> putNote(s, 0, 0, 0, Q, 60, null, 0));
        assertKey(ERR_VELOCITY_OUT_OF_RANGE, () -> putNote(s, 0, 0, 0, Q, 60, null, 128));
        assertKey(ERR_STAFF_OUT_OF_RANGE, () -> putNote(s, 0, 1, 0, Q, 60, null, 100));
        assertKey(ERR_STAFF_OUT_OF_RANGE, () -> putNote(s, 0, -1, 0, Q, 60, null, 100));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> putNote(s, 1, 0, 0, Q, 60, null, 100));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> putNote(s, -1, 0, 0, Q, 60, null, 100));
        assertKey(ERR_BAD_DURATION, () -> putNote(s, 0, 0, 0, null, 60, null, 100));
        assertKey(ERR_BAD_DURATION, () -> putNote(s, 0, 0, 0, new NotatedValue(7, 0), 60, null, 100));
        assertKey(ERR_BAD_DURATION, () -> putNote(s, 0, 0, 0, new NotatedValue(6, 2), 60, null, 100));
        assertKey(ERR_SPELLING_MISMATCH, () -> putNote(s, 0, 0, 0, Q, 60, new Spelling(1, 0), 100));
        assertKey(ERR_SPELLING_MISMATCH, () -> putNote(s, 0, 0, 0, Q, 60, new Spelling(0, 5), 100));
        // 边界值可以
        ok(putNote(s, 0, 0, 0, Q, 0, null, 1));
        ok(putNote(s, 0, 0, 0, Q, 127, null, 127));
        ok(putNote(s, 0, 0, 0, new NotatedValue(NotatedValue.SIXTY_FOURTH, 1), 60, null, 127));
    }

    @Test
    void putRestClears() {
        Score s = score(treble(c(0, 960, 60), c(960, 480, 62), c(1440, 480, 64)));
        Score r = ok(putRest(s, 0, 0, 480, H)); // [480, 1440)
        assertEquals(List.of(c(0, 480, 60), c(1440, 480, 64)), events(r, 0, 0));
        assertSame(r, putRest(r, 0, 0, 480, H), "nothing to clear");
        Score grand = score(part(StaffType.GRAND, voice(0, c(0, 480, 72))));
        assertSame(grand, putRest(grand, 0, 1, 0, W), "no voice on staff -> unchanged, no voice created");
        assertKey(ERR_STAFF_OUT_OF_RANGE, () -> putRest(s, 0, 1, 0, Q));
        assertKey(ERR_TICK_OUT_OF_RANGE, () -> putRest(s, 0, 0, -480, Q));
        assertKey(ERR_BAD_DURATION, () -> putRest(s, 0, 0, 0, new NotatedValue(-1, 0)));
    }

    @Test
    void removeNoteAndLastPitchOfChord() {
        Score s = ok(score(treble(c(0, 480, 60, 64, 67), c(480, 480, 62))));
        Score r = ok(removeNote(s, new NoteRef(0, 0, 0, 64)));
        assertEquals(List.of(60, 67), midis(events(r, 0, 0).get(0)));
        r = ok(removeNote(r, new NoteRef(0, 0, 0, 60)));
        r = ok(removeNote(r, new NoteRef(0, 0, 0, 67)));
        assertEquals(List.of(c(480, 480, 62)), events(r, 0, 0));
        r = ok(removeNote(r, new NoteRef(0, 0, 480, 62)));
        assertTrue(events(r, 0, 0).isEmpty());
        assertEquals(1, r.parts().get(0).voices().size(), "voice kept");
    }

    @Test
    void removeNoteClearsTieIntoIt() {
        Score s = ok(score(treble(tied(0, 480, 60), c(480, 480, 60, 64))));
        Score r = ok(removeNote(s, new NoteRef(0, 0, 480, 60)));
        assertFalse(tieOf(r, 0, 60));
        Score r2 = ok(removeNote(s, new NoteRef(0, 0, 480, 64)));
        assertTrue(tieOf(r2, 0, 60));
    }

    @Test
    void removeNoteNotFound() {
        Score s = score(treble(c(0, 480, 60), RestEvent.of(480, 480)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(0, 0, 0, 61)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(0, 0, 240, 60)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(0, 0, 480, 60)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(0, 1, 0, 60)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(1, 0, 0, 60)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> removeNote(s, new NoteRef(-1, -1, 0, 60)));
    }

    @Test
    void removeEvent() {
        Score s = ok(score(treble(c(0, 480, 60, 64), RestEvent.of(480, 480), c(960, 480, 62))));
        Score r = ok(ScoreOps.removeEvent(s, new EventRef(0, 0, 0)));
        assertEquals(List.of(RestEvent.of(480, 480), c(960, 480, 62)), events(r, 0, 0));
        r = ok(ScoreOps.removeEvent(r, new EventRef(0, 0, 480)));
        assertEquals(List.of(c(960, 480, 62)), events(r, 0, 0));
        Score fr = r;
        assertKey(ERR_EVENT_NOT_FOUND, () -> ScoreOps.removeEvent(fr, new EventRef(0, 0, 0)));
        assertKey(ERR_EVENT_NOT_FOUND, () -> ScoreOps.removeEvent(fr, new EventRef(0, 3, 960)));
        assertKey(ERR_EVENT_NOT_FOUND, () -> ScoreOps.removeEvent(fr, new EventRef(2, 0, 960)));
    }

    @Test
    void setDurationLonger() {
        Score s = score(treble(c(0, 480, 60), c(480, 480, 62), c(960, 480, 64), c(1440, BAR, 65)));
        Score r = ok(setDuration(s, new EventRef(0, 0, 0), H)); // [0, 960)
        assertEquals(List.of(c(0, 960, 60), c(960, 480, 64), c(1440, BAR, 65)), events(r, 0, 0));
        Score r2 = ok(setDuration(r, new EventRef(0, 0, 960), H)); // [960, 1920) 吃掉起点在 1440 的长音
        assertEquals(List.of(c(0, 960, 60), c(960, 960, 64)), events(r2, 0, 0));
    }

    @Test
    void setDurationShorterLeavesGapAndDropsHints() {
        ChordEvent hinted = new ChordEvent(0, 960, List.of(NotePitch.of(60)), 100, null, new NotatedValue(NotatedValue.HALF, 0));
        Score s = ok(score(treble(hinted, c(960, 480, 62))));
        Score r = ok(setDuration(s, new EventRef(0, 0, 0), Q));
        assertEquals(List.of(c(0, 480, 60), c(960, 480, 62)), events(r, 0, 0));
        // 同时长、带提示 → 去掉提示
        Score r2 = ok(setDuration(s, new EventRef(0, 0, 0), H));
        assertNull(events(r2, 0, 0).get(0).notated());
        // 同时长、无提示 → 不变
        assertSame(r, setDuration(r, new EventRef(0, 0, 0), Q));
    }

    @Test
    void setDurationOfRestAndTies() {
        Score s = ok(score(treble(RestEvent.of(0, 480), tied(480, 480, 60), c(960, 480, 60))));
        Score r = ok(setDuration(s, new EventRef(0, 0, 0), DQ));
        // 休止变长到 720：起点 480 的音整个被删
        assertEquals(List.of(RestEvent.of(0, 720), c(960, 480, 60)), events(r, 0, 0));
        // 截短带延音线的音 → 不再紧接后继 → 延音线去掉
        Score r2 = ok(setDuration(s, new EventRef(0, 0, 480), E));
        assertFalse(tieOf(r2, 480, 60));
        Score fs = s;
        assertKey(ERR_EVENT_NOT_FOUND, () -> setDuration(fs, new EventRef(0, 0, 100), Q));
        assertKey(ERR_BAD_DURATION, () -> setDuration(fs, new EventRef(0, 0, 0), new NotatedValue(0, 4)));
    }
}
