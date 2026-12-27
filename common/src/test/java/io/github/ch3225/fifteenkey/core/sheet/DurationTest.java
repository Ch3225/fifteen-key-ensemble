package io.github.ch3225.fifteenkey.core.sheet;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DurationTest {
    @Test
    void representableLengths() {
        assertEquals(Duration.SIXTEENTH, Duration.ofSixteenths(1));
        assertEquals(Duration.DOTTED_EIGHTH, Duration.ofSixteenths(3));
        assertEquals(Duration.DOTTED_QUARTER, Duration.ofSixteenths(6));
        assertEquals(Duration.DOTTED_HALF, Duration.ofSixteenths(12));
        assertEquals(Duration.WHOLE, Duration.ofSixteenths(16));
        assertNull(Duration.ofSixteenths(5));
        assertNull(Duration.ofSixteenths(7));
        assertNull(Duration.ofSixteenths(10));
        assertNull(Duration.ofSixteenths(0));
    }

    @Test
    void sixteenthsRoundTrip() {
        for (int n : new int[]{1, 2, 3, 4, 6, 8, 12, 16}) {
            assertEquals(n, Duration.ofSixteenths(n).sixteenths());
        }
    }

    @Test
    void dottedSixteenthRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Duration(NoteValue.SIXTEENTH, true));
    }

    @Test
    void timeSignatureRanks() {
        TimeSignature t = TimeSignature.FOUR_FOUR;
        assertEquals(3, t.rank(8));
        assertEquals(2, t.rank(4));
        assertEquals(1, t.rank(6));
        assertEquals(0, t.rank(5));
        assertEquals(3, TimeSignature.SIX_EIGHT.rank(6));
        assertEquals(1, TimeSignature.SIX_EIGHT.rank(4));
        assertEquals(2, TimeSignature.THREE_FOUR.rank(8));
        assertEquals("6/8", TimeSignature.SIX_EIGHT.label());
    }
}
