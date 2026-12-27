package io.github.ch3225.fifteenkey.core.sheet;

import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.sheet;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BeamingTest {
    private static List<Integer> groups(TimeSignature ts, int[]... notes) {
        return MeasureLayout.layout(sheet(notes), TestSheets.grid16(ts)).get(0).beamGroups();
    }

    @Test
    void eighthsBeamedPerQuarterBeat() {
        assertEquals(List.of(0, 0, 1, 1, -1, -1),
                groups(TimeSignature.FOUR_FOUR, new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 2},
                        new int[]{65, 6, 2}, new int[]{67, 8, 4}, new int[]{67, 12, 4}));
    }

    @Test
    void dottedEighthSixteenthBeamed() {
        assertEquals(List.of(0, 0, 1, 1, -1),
                groups(TimeSignature.FOUR_FOUR, new int[]{60, 0, 3}, new int[]{62, 3, 2}, new int[]{64, 5, 3},
                        new int[]{65, 8, 8}));
    }

    @Test
    void restsBreakBeams() {
        // e re | e e | rh：第 1 拍的单个八分不连梁
        assertEquals(List.of(-1, -1, 0, 0, -1),
                groups(TimeSignature.FOUR_FOUR, new int[]{60, 0, 2}, new int[]{62, 4, 2}, new int[]{64, 6, 2}));
    }

    @Test
    void sixEightBeamsByDottedQuarter() {
        assertEquals(List.of(0, 0, 0, 1, 1, 1),
                groups(TimeSignature.SIX_EIGHT, new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 2},
                        new int[]{65, 6, 2}, new int[]{67, 8, 2}, new int[]{69, 10, 2}));
        // 四分打断：q e 不连
        assertEquals(List.of(-1, -1, 0, 0, 0),
                groups(TimeSignature.SIX_EIGHT, new int[]{60, 0, 4}, new int[]{62, 4, 2}, new int[]{64, 6, 2},
                        new int[]{65, 8, 2}, new int[]{67, 10, 2}));
    }

    @Test
    void sixteenthsInOneBeat() {
        assertEquals(List.of(0, 0, 0, 0, -1, -1),
                groups(TimeSignature.FOUR_FOUR, new int[]{60, 0, 1}, new int[]{62, 1, 1}, new int[]{64, 2, 1},
                        new int[]{65, 3, 1}, new int[]{67, 4, 4}));
    }
}
