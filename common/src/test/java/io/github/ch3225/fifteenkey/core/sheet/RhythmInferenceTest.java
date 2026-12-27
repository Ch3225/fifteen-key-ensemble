package io.github.ch3225.fifteenkey.core.sheet;

import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.sheet;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RhythmInferenceTest {
    /** 4/4 旋律：八分音符 = 2 格（每四分 4 格）。 */
    @Test
    void simpleMelodyTwoSlotsPerEighth() {
        SheetData s = sheet(
                new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 2}, new int[]{65, 6, 2},
                new int[]{67, 8, 4}, new int[]{67, 12, 4},
                new int[]{69, 16, 2}, new int[]{69, 18, 2}, new int[]{69, 20, 2}, new int[]{69, 22, 2},
                new int[]{67, 24, 8});
        RhythmGrid g = RhythmInference.infer(s);
        assertEquals(4, g.slotsPerBeat());
        assertEquals(TimeSignature.FOUR_FOUR, g.timeSignature());
        assertEquals("e e e e q q | e e e e h", TestSheets.describe(MeasureLayout.layout(s, g)));
    }

    /** 3/4 圆舞曲：四分 = 2 格，hl = 6 → 每小节 3 拍。 */
    @Test
    void waltzWithHighlight() {
        SheetData s = sheet(6,
                new int[]{60, 0, 4}, new int[]{64, 4, 2},
                new int[]{67, 6, 2}, new int[]{67, 8, 2}, new int[]{64, 10, 2},
                new int[]{62, 12, 4}, new int[]{59, 16, 2},
                new int[]{60, 18, 6});
        RhythmGrid g = RhythmInference.infer(s);
        assertEquals(2, g.slotsPerBeat());
        assertEquals(TimeSignature.THREE_FOUR, g.timeSignature());
        assertEquals("h q | q q q | h q | h.", TestSheets.describe(MeasureLayout.layout(s, g)));
    }

    /** hl 为默认 12 时视为未设置 → 4/4。 */
    @Test
    void defaultHighlightMeansFourFour() {
        SheetData s = sheet(12, new int[]{60, 0, 4}, new int[]{62, 4, 4}, new int[]{64, 8, 4});
        assertEquals(TimeSignature.FOUR_FOUR, RhythmInference.infer(s).timeSignature());
    }

    /** 附点节奏：附点八分 + 十六分（每四分 4 格）。 */
    @Test
    void dottedRhythm() {
        SheetData s = sheet(
                new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 3}, new int[]{65, 7, 1},
                new int[]{67, 8, 2}, new int[]{65, 10, 2}, new int[]{64, 12, 3}, new int[]{62, 15, 1},
                new int[]{60, 16, 2}, new int[]{62, 18, 2}, new int[]{64, 20, 2}, new int[]{62, 22, 2},
                new int[]{60, 24, 8});
        RhythmGrid g = RhythmInference.infer(s);
        assertEquals(4, g.slotsPerBeat());
        assertEquals("e e e. s e e e. s | e e e e h", TestSheets.describe(MeasureLayout.layout(s, g)));
    }

    /** 较粗的网格：八分 = 3 格 → 每四分 6 格。 */
    @Test
    void coarserGrid() {
        SheetData s = sheet(new int[]{60, 0, 3}, new int[]{62, 3, 3}, new int[]{64, 6, 3}, new int[]{65, 9, 3},
                new int[]{67, 12, 6}, new int[]{67, 18, 6});
        assertEquals(6, RhythmInference.infer(s).slotsPerBeat());
    }

    @Test
    void highlightTwoBeats() {
        SheetData s = sheet(8, new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 4}, new int[]{60, 8, 8});
        RhythmGrid g = RhythmInference.infer(s);
        assertEquals(4, g.slotsPerBeat());
        assertEquals(TimeSignature.TWO_FOUR, g.timeSignature());
    }

    @Test
    void emptyAndManualOverride() {
        RhythmGrid g = RhythmInference.infer(sheet());
        assertEquals(4, g.slotsPerBeat());
        RhythmGrid manual = new RhythmGrid(6, TimeSignature.SIX_EIGHT);
        assertEquals(TimeSignature.SIX_EIGHT, manual.timeSignature());
        assertThrows(IllegalArgumentException.class, () -> new RhythmGrid(0, TimeSignature.FOUR_FOUR));
    }

    @Test
    void modeTieTakesSmaller() {
        assertEquals(1, RhythmInference.mode(java.util.List.of(3, 1, 3, 1)));
        assertEquals(2, RhythmInference.mode(java.util.List.of(2, 2, 4)));
    }
}
