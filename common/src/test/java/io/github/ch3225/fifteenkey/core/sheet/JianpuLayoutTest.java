package io.github.ch3225.fifteenkey.core.sheet;

import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.sheet;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class JianpuLayoutTest {
    private static JianpuLayout.Score score(TimeSignature ts, int tonic, int ref, int[]... notes) {
        return JianpuLayout.layout(MeasureLayout.layout(sheet(notes), TestSheets.grid16(ts)), tonic, ref);
    }

    @Test
    void degreesAndSharpsInC() {
        int[][] expect = {{1, 0}, {1, 1}, {2, 0}, {2, 1}, {3, 0}, {4, 0}, {4, 1}, {5, 0}, {5, 1}, {6, 0}, {6, 1}, {7, 0}};
        for (int i = 0; i < 12; i++) {
            JianpuLayout.Pitch p = JianpuLayout.pitchOf(60 + i, 60);
            assertEquals(expect[i][0], p.degree());
            assertEquals(expect[i][1] == 1 ? Accidental.SHARP : Accidental.NONE, p.accidental());
            assertEquals(0, p.octaveDots());
        }
    }

    @Test
    void octaveDotsRelativeToRef() {
        assertEquals(new JianpuLayout.Pitch(1, Accidental.NONE, 1), JianpuLayout.pitchOf(72, 60));
        assertEquals(new JianpuLayout.Pitch(7, Accidental.NONE, -1), JianpuLayout.pitchOf(59, 60));
        assertEquals(new JianpuLayout.Pitch(5, Accidental.NONE, -2), JianpuLayout.pitchOf(43, 60));
        // G 大调，1 = G4(55)：F#4(54) 是低音 7，F#5(66) 是中音 7
        assertEquals(new JianpuLayout.Pitch(7, Accidental.NONE, -1), JianpuLayout.pitchOf(66, 67));
        assertEquals(new JianpuLayout.Pitch(7, Accidental.NONE, 0), JianpuLayout.pitchOf(78, 67));
        assertEquals(new JianpuLayout.Pitch(4, Accidental.SHARP, 0), JianpuLayout.pitchOf(73, 67));
    }

    @Test
    void durationMarks() {
        JianpuLayout.Score s = score(TimeSignature.FOUR_FOUR, 0, 60,
                new int[]{60, 0, 6}, new int[]{62, 6, 2}, new int[]{64, 8, 3}, new int[]{65, 11, 1},
                new int[]{67, 12, 4},
                new int[]{67, 16, 8}, new int[]{69, 24, 8},
                new int[]{71, 32, 12}, new int[]{72, 44, 4},
                new int[]{72, 48, 16});
        List<JianpuLayout.Symbol> b0 = s.bars().get(0).symbols();
        assertMarks(b0.get(0), 0, 0, true);   // 附点四分
        assertMarks(b0.get(1), 1, 0, false);  // 八分
        assertMarks(b0.get(2), 1, 0, true);   // 附点八分：一条减时线 + 附点
        assertMarks(b0.get(3), 2, 0, false);  // 十六分：两条
        assertMarks(b0.get(4), 0, 0, false);
        assertMarks(s.bars().get(1).symbols().get(0), 0, 1, false); // 二分 "5 -"
        assertMarks(s.bars().get(2).symbols().get(0), 0, 2, false); // 附点二分 "7 - -"
        assertMarks(s.bars().get(3).symbols().get(0), 0, 3, false); // 全音符 "1 - - -"
        assertEquals(-1, b0.get(0).underlineGroup());
        assertEquals(-1, b0.get(1).underlineGroup()); // 第 2 拍后半的单个八分
        assertEquals(0, b0.get(2).underlineGroup());  // 附点八分 + 十六分 连成一组
        assertEquals(0, b0.get(3).underlineGroup());
        assertTrue(s.bars().get(3).isFinal());
    }

    private static void assertMarks(JianpuLayout.Symbol sym, int underlines, int dashes, boolean dot) {
        assertEquals(underlines, sym.underlines(), "underlines");
        assertEquals(dashes, sym.dashes(), "dashes");
        assertEquals(dot, sym.dot(), "dot");
    }

    @Test
    void longRestsAreOneZeroPerBeat() {
        JianpuLayout.Score s = score(TimeSignature.FOUR_FOUR, 0, 60, new int[]{60, 16, 8});
        List<JianpuLayout.Symbol> b0 = s.bars().get(0).symbols();
        assertEquals(4, b0.size());
        for (JianpuLayout.Symbol z : b0) {
            assertTrue(z.rest());
            assertEquals(0, z.dashes());
            assertEquals(0, z.underlines());
        }
        List<JianpuLayout.Symbol> b1 = s.bars().get(1).symbols();
        assertEquals(3, b1.size()); // "1 -  0 0"
        assertEquals(1, b1.get(0).dashes());
        assertTrue(b1.get(1).rest() && b1.get(2).rest());
    }

    @Test
    void shortRestsKeepUnderlines() {
        JianpuLayout.Score s = score(TimeSignature.FOUR_FOUR, 0, 60, new int[]{60, 2, 2}, new int[]{62, 4, 12});
        JianpuLayout.Symbol r = s.bars().get(0).symbols().get(0);
        assertTrue(r.rest());
        assertEquals(1, r.underlines());
    }

    @Test
    void sixEightWholeBarRestIsTwoDottedZeros() {
        JianpuLayout.Score s = score(TimeSignature.SIX_EIGHT, 0, 60, new int[]{60, 12, 12});
        List<JianpuLayout.Symbol> b0 = s.bars().get(0).symbols();
        assertEquals(2, b0.size());
        assertTrue(b0.get(0).rest() && b0.get(0).dot());
        assertEquals("6/8", s.timeSignature());
    }

    @Test
    void tiesAndChords() {
        JianpuLayout.Score s = score(TimeSignature.FOUR_FOUR, 0, 60, new int[]{60, 4, 8}, new int[]{64, 4, 8});
        List<JianpuLayout.Symbol> b0 = s.bars().get(0).symbols();
        assertEquals(2, b0.get(1).pitches().size());
        assertTrue(b0.get(1).tieToNext());
        assertFalse(b0.get(2).tieToNext());
        assertEquals(3, b0.get(1).pitches().get(1).degree());
    }

    @Test
    void keyLabels() {
        assertEquals("1=C", JianpuLayout.keyLabel(0));
        assertEquals("1=bD", JianpuLayout.keyLabel(1));
        assertEquals("1=bE", JianpuLayout.keyLabel(3));
        assertEquals("1=#F", JianpuLayout.keyLabel(6));
        assertEquals("1=bB", JianpuLayout.keyLabel(10));
        assertEquals("1=G", score(TimeSignature.THREE_FOUR, 7, 67, new int[]{67, 0, 4}).keyLabel());
    }

    @Test
    void refPitchValidationAndAuto() {
        assertThrows(IllegalArgumentException.class, () -> JianpuLayout.layout(List.of(), 7, 60));
        assertEquals(67, JianpuLayout.autoRefPitch(sheet(new int[]{69, 0, 1}, new int[]{71, 1, 1}, new int[]{74, 2, 1}), 7));
        assertEquals(55, JianpuLayout.autoRefPitch(sheet(new int[]{62, 0, 1}), 7));
    }
}
