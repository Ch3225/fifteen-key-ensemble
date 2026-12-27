package io.github.ch3225.fifteenkey.core.notate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.Spelling;
import org.junit.jupiter.api.Test;

class StaffPitchTest {
    @Test
    void trebleBasics() {
        assertEquals(0, StaffPitch.positionOf(new Spelling(2, 0), 64, Clef.TREBLE)); // E4 最下线
        assertEquals(64, StaffPitch.midiAt(0, Clef.TREBLE, 0));
        assertEquals(71, StaffPitch.midiAt(4, Clef.TREBLE, 0)); // B4 中间线
        assertEquals(60, StaffPitch.midiAt(-2, Clef.TREBLE, 0)); // C4 下加一线
        assertEquals(78, StaffPitch.midiAt(8, Clef.TREBLE, 1)); // G 大调 F5 线 → ♯F5
        assertEquals(new Spelling(3, 1), StaffPitch.spellingAt(8, Clef.TREBLE, 1));
        assertEquals(70, StaffPitch.midiAt(4, Clef.TREBLE, -1)); // F 大调 ♭B4
    }

    @Test
    void bassBasics() {
        assertEquals(43, StaffPitch.midiAt(0, Clef.BASS, 0)); // G2
        assertEquals(57, StaffPitch.midiAt(8, Clef.BASS, 0)); // A3
        assertEquals(60, StaffPitch.midiAt(10, Clef.BASS, 0)); // C4 上加一线
        assertEquals(46, StaffPitch.midiAt(2, Clef.BASS, -1)); // ♭B2
        assertEquals(54, StaffPitch.midiAt(6, Clef.BASS, 2)); // D 大调 ♯F3
    }

    @Test
    void explicitAlter() {
        assertEquals(65, StaffPitch.midiOf(1, Clef.TREBLE, 0));
        assertEquals(66, StaffPitch.midiOf(1, Clef.TREBLE, 1));
        assertEquals(63, StaffPitch.midiOf(1, Clef.TREBLE, -2));
    }

    @Test
    void enharmonicEdgesUseSpelledOctave() {
        assertEquals(-3, StaffPitch.positionOf(new Spelling(6, 1), 60, Clef.TREBLE)); // ♯B3
        assertEquals(-2, StaffPitch.positionOf(new Spelling(0, -1), 59, Clef.TREBLE)); // ♭C4
    }

    @Test
    void roundTripsInAllKeysAndBothClefs() {
        for (Clef clef : Clef.values()) {
            for (int f = -7; f <= 7; f++) {
                for (int pos = -8; pos <= 16; pos++) {
                    int midi = StaffPitch.midiAt(pos, clef, f);
                    Spelling sp = StaffPitch.spellingAt(pos, clef, f);
                    assertTrue(sp.matches(midi));
                    assertEquals(pos, StaffPitch.positionOf(sp, midi, clef), clef + " " + f + " " + pos);
                    assertEquals(sp, Spelling.auto(midi, f), "key-scale note is auto-spelled the same");
                }
            }
        }
    }

    @Test
    void names() {
        assertEquals("E5", StaffPitch.name(76, null));
        assertEquals("♯F4", StaffPitch.name(66, new Spelling(3, 1)));
        assertEquals("♭B3", StaffPitch.name(58, new Spelling(6, -1)));
        assertEquals("♯B3", StaffPitch.name(60, new Spelling(6, 1)));
        assertEquals("♭C4", StaffPitch.name(59, new Spelling(0, -1)));
        assertEquals("C4", StaffPitch.name(60, null));
        assertEquals("♯C4", StaffPitch.name(61, null));
    }
}
