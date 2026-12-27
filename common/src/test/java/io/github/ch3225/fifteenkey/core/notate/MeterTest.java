package io.github.ch3225.fifteenkey.core.notate;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeterTest {
    private static List<Integer> beatLengths(Meter m) {
        List<Integer> out = new ArrayList<>();
        for (Meter.Beat b : m.beats()) out.add(b.length());
        return out;
    }

    @Test
    void fourFour() {
        Meter m = new Meter(4, 4);
        assertEquals(1920, m.measureTicks());
        assertEquals(List.of(480, 480, 480, 480), beatLengths(m));
        assertEquals(240, m.beats().get(0).subdivision());
        assertEquals(List.of(960), m.majorDivisions());
        assertTrue(m.isSimple());
        assertEquals(Meter.DOWNBEAT, m.strength(0));
        assertEquals(Meter.MAJOR, m.strength(960));
        assertEquals(Meter.BEAT, m.strength(480));
        assertEquals(Meter.SUBDIVISION, m.strength(240));
        assertEquals(600, m.strength(120));
        assertEquals(500, m.strength(60));
        assertEquals(400, m.strength(30));
        assertEquals(0, m.strength(10));
        assertEquals(2, m.beatIndexAt(1000));
    }

    @Test
    void threeFourAndTwoFour() {
        Meter m = new Meter(3, 4);
        assertEquals(1440, m.measureTicks());
        assertEquals(List.of(480, 480, 480), beatLengths(m));
        assertEquals(List.of(), m.majorDivisions());
        Meter t = new Meter(2, 4);
        assertEquals(960, t.measureTicks());
        assertEquals(List.of(480, 480), beatLengths(t));
        assertEquals(List.of(), t.majorDivisions());
        assertTrue(t.isSimple());
    }

    @Test
    void compoundSixEightNineTwelve() {
        Meter m = new Meter(6, 8);
        assertEquals(1440, m.measureTicks());
        assertEquals(List.of(720, 720), beatLengths(m));
        assertEquals(240, m.beats().get(0).subdivision());
        assertTrue(m.beats().get(0).ternary());
        assertFalse(m.isSimple());
        assertEquals(Meter.BEAT, m.strength(720));
        assertEquals(Meter.SUBDIVISION, m.strength(240));
        assertEquals(600, m.strength(120));
        assertEquals(List.of(720, 720, 720), beatLengths(new Meter(9, 8)));
        Meter twelve = new Meter(12, 8);
        assertEquals(List.of(1440), twelve.majorDivisions());
        assertEquals(List.of(720), beatLengths(new Meter(3, 8)));
        assertEquals(List.of(1440, 1440), beatLengths(new Meter(6, 4)));
    }

    @Test
    void fiveFourIsThreePlusTwo() {
        Meter m = new Meter(5, 4);
        assertEquals(2400, m.measureTicks());
        assertEquals(5, m.beats().size());
        assertEquals(List.of(1440), m.majorDivisions());
        assertEquals(Meter.MAJOR, m.strength(1440));
    }

    @Test
    void additiveEighths() {
        assertEquals(List.of(480, 480, 720), beatLengths(new Meter(7, 8)));
        assertEquals(List.of(480, 720), beatLengths(new Meter(5, 8)));
        assertEquals(List.of(480, 480), beatLengths(new Meter(4, 8)));
        assertTrue(new Meter(4, 8).isSimple());
        assertFalse(new Meter(7, 8).isSimple());
    }

    @Test
    void cutTime() {
        Meter m = new Meter(2, 2);
        assertEquals(List.of(960, 960), beatLengths(m));
        assertEquals(480, m.beats().get(0).subdivision());
    }

    @Test
    void rejectsBadDenominator() {
        assertThrows(IllegalArgumentException.class, () -> new Meter(4, 3));
        assertThrows(IllegalArgumentException.class, () -> new Meter(0, 4));
    }
}
