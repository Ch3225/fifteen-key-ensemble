package io.github.ch3225.fifteenkey.core.sheet;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class KeyMappingTest {
    @Test
    void mapsScaleNotes() {
        assertEquals(0, KeyMapping.toFifteenKey(48, 48));
        assertEquals(1, KeyMapping.toFifteenKey(50, 48));
        assertEquals(7, KeyMapping.toFifteenKey(60, 48));
        assertEquals(14, KeyMapping.toFifteenKey(72, 48));
        assertEquals(4, KeyMapping.toFifteenKey(62, 55));
    }

    @Test
    void rejectsOutOfRangeAndChromatic() {
        assertEquals(-1, KeyMapping.toFifteenKey(49, 48));
        assertEquals(-1, KeyMapping.toFifteenKey(47, 48));
        assertEquals(-1, KeyMapping.toFifteenKey(73, 48));
        assertEquals(-1, KeyMapping.toFifteenKey(54, 48));
    }
}
