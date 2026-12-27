package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.sheet.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModelTest {
    @Test
    void spellingMatchesPitchClass() {
        assertTrue(new Spelling(0, 0).matches(60));   // C
        assertTrue(new Spelling(6, 1).matches(60));   // B#
        assertTrue(new Spelling(1, -2).matches(60));  // Dbb
        assertFalse(new Spelling(0, 1).matches(60));
        assertFalse(new Spelling(7, 0).isValid());
        assertFalse(new Spelling(7, 0).matches(60));
        assertEquals(-1, new Spelling(0, 3).pitchClass());
        assertEquals(11, new Spelling(0, -1).pitchClass()); // Cb
    }

    @Test
    void autoSpellingFollowsKeySignature() {
        assertEquals(new Spelling(0, 1), Spelling.auto(61, 2));   // D 大调：C#
        assertEquals(new Spelling(1, -1), Spelling.auto(61, -3)); // Eb 大调：Db
        assertEquals(new Spelling(2, 1), Spelling.auto(65, 6));   // F# 大调：E#
        assertEquals(new Spelling(4, 0), Spelling.auto(67, 0));   // G
    }

    @Test
    void notatedNominalTicks() {
        assertEquals(1920, new NotatedValue(NotatedValue.WHOLE, 0).nominalTicks());
        assertEquals(480, new NotatedValue(NotatedValue.QUARTER, 0).nominalTicks());
        assertEquals(720, new NotatedValue(NotatedValue.QUARTER, 1).nominalTicks());
        assertEquals(1680, new NotatedValue(NotatedValue.HALF, 2).nominalTicks());
        assertEquals(30, new NotatedValue(NotatedValue.SIXTY_FOURTH, 0).nominalTicks());
        assertEquals(45, new NotatedValue(NotatedValue.SIXTY_FOURTH, 1).nominalTicks());
        assertEquals(-1, new NotatedValue(NotatedValue.SIXTY_FOURTH, 2).nominalTicks());
        assertEquals(-1, new NotatedValue(NotatedValue.THIRTY_SECOND, 3).nominalTicks());
        assertEquals(-1, new NotatedValue(7, 0).nominalTicks());
        assertEquals(-1, new NotatedValue(2, 4).nominalTicks());
        assertEquals(new NotatedValue(NotatedValue.EIGHTH, 1), NotatedValue.of(Duration.DOTTED_EIGHTH));
        assertEquals(new NotatedValue(NotatedValue.WHOLE, 0), NotatedValue.of(Duration.WHOLE));
        assertEquals(new NotatedValue(NotatedValue.SIXTEENTH, 0), NotatedValue.of(Duration.SIXTEENTH));
    }

    @Test
    void chordNeedsPitchAndHelpersWork() {
        assertThrows(IllegalArgumentException.class, () -> new ChordEvent(0, 480, List.of(), 64, null, null));
        ChordEvent c = ChordEvent.of(0, 480, 70, 60, 64, 67);
        assertTrue(c.contains(64));
        assertFalse(c.contains(65));
        assertEquals(480, c.endTick());
        assertTrue(NotePitch.of(60).withTie(true).tieNext());
        assertEquals(new RestEvent(5, 10, null, null), RestEvent.of(5, 10));
        assertEquals(960, new Voice(0, List.of(c, RestEvent.of(480, 480))).endTick());
    }

    @Test
    void codesRoundTrip() {
        for (StaffType t : StaffType.values()) assertEquals(t, StaffType.fromCode(t.code()));
        for (Dynamic d : Dynamic.values()) assertEquals(d, Dynamic.fromCode(d.code()));
        for (Glissando.Type g : Glissando.Type.values()) assertEquals(g, Glissando.Type.fromCode(g.code()));
        assertThrows(IllegalArgumentException.class, () -> StaffType.fromCode(9));
        assertThrows(IllegalArgumentException.class, () -> Dynamic.fromCode(-1));
        assertThrows(IllegalArgumentException.class, () -> Glissando.Type.fromCode(5));
        assertEquals(2, StaffType.GRAND.staffCount());
        assertEquals(1, StaffType.SINGLE_BASS.staffCount());
    }

    @Test
    void nullNamesBecomeEmptyAndListsAreCopied() {
        assertEquals("", new ScoreMeta(null, null, 0).title());
        assertEquals("", new Part(null, 0, StaffType.SINGLE_TREBLE, List.of()).name());
        java.util.ArrayList<Event> mutable = new java.util.ArrayList<>(List.of(ChordEvent.of(0, 1, 1, 60)));
        Voice v = new Voice(0, mutable);
        mutable.clear();
        assertEquals(1, v.events().size());
        assertThrows(UnsupportedOperationException.class, () -> v.events().clear());
    }
}
