package io.github.ch3225.fifteenkey.core.sheet;

import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.layout;
import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.sheet;
import static io.github.ch3225.fifteenkey.core.sheet.TimeSignature.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class MeasureLayoutTest {
    // ---- 4/4 ----

    @Test
    void syncopatedQuarterHalfQuarter() {
        // 第 2 拍开始的二分音符跨小节中部 → 两个四分连音
        assertEquals("q q~ q q", layout(FOUR_FOUR, new int[]{60, 0, 4}, new int[]{62, 4, 8}, new int[]{60, 12, 4}));
    }

    @Test
    void halvesOnBeatsOneAndThree() {
        assertEquals("h h", layout(FOUR_FOUR, new int[]{60, 0, 8}, new int[]{62, 8, 8}));
    }

    @Test
    void dottedHalfOnBeatOneAndWhole() {
        assertEquals("h. q | w", layout(FOUR_FOUR, new int[]{60, 0, 12}, new int[]{62, 12, 4}, new int[]{64, 16, 16}));
    }

    @Test
    void dottedHalfOnBeatTwoIsSplitAtMiddle() {
        assertEquals("rq q~ h", layout(FOUR_FOUR, new int[]{60, 4, 12}));
    }

    @Test
    void tieAcrossBarLine() {
        assertEquals("rh rq q~ | q rq rh", layout(FOUR_FOUR, new int[]{60, 12, 8}));
    }

    @Test
    void tieFlagsAndSourceIndices() {
        List<Measure> ms = MeasureLayout.layout(sheet(new int[]{60, 12, 8}), TestSheets.grid16(FOUR_FOUR));
        NoteEvent first = (NoteEvent) ms.get(0).events().get(2);
        NoteEvent second = (NoteEvent) ms.get(1).events().get(0);
        assertTrue(first.tieToNext());
        assertFalse(first.tieFromPrevious());
        assertTrue(second.tieFromPrevious());
        assertFalse(second.tieToNext());
        assertEquals(List.of(0), second.sourceIndices());
        assertEquals(12, first.start());
        assertEquals(16, ms.get(1).absoluteStart());
    }

    @Test
    void eighthQuarterEighthWithinHalfBar() {
        assertEquals("e q e h", layout(FOUR_FOUR, new int[]{60, 0, 2}, new int[]{62, 2, 4}, new int[]{64, 6, 2},
                new int[]{65, 8, 8}));
    }

    @Test
    void syncopationAcrossMiddleIsTied() {
        // 从 2.5 拍开始的四分跨越小节中部 → 八分连八分
        assertEquals("q e e~ e e q", layout(FOUR_FOUR, new int[]{60, 0, 4}, new int[]{62, 4, 2},
                new int[]{64, 6, 4}, new int[]{65, 10, 2}, new int[]{67, 12, 4}));
    }

    @Test
    void offBeatHalfFromBeatOneAndHalf() {
        // [2,10)：八分 + 附点四分（跨第 2 拍）连到第 3 拍上的八分
        assertEquals("e q.~ e e q", layout(FOUR_FOUR, new int[]{60, 0, 2}, new int[]{62, 2, 8},
                new int[]{64, 10, 2}, new int[]{65, 12, 4}));
    }

    @Test
    void sixteenthCrossingBeatIsTied() {
        assertEquals("e. s~ s e. h", layout(FOUR_FOUR, new int[]{60, 0, 3}, new int[]{62, 3, 2},
                new int[]{64, 5, 3}, new int[]{65, 8, 8}));
    }

    @Test
    void nonRepresentableLengths() {
        // 5 = 四分 + 十六分；10 = 二分 + 八分；7 从拍点开始 = 四分 + 附点八分；15 = 二分 + 四分 + 附点八分
        assertEquals("q~ s rs re rh", layout(FOUR_FOUR, new int[]{60, 0, 5}));
        assertEquals("h~ e re rq", layout(FOUR_FOUR, new int[]{60, 0, 10}));
        assertEquals("q~ e. rs rh", layout(FOUR_FOUR, new int[]{60, 0, 7}));
        assertEquals("h~ q~ e. rs", layout(FOUR_FOUR, new int[]{60, 0, 15}));
        assertEquals("rs e.~ q~ h", layout(FOUR_FOUR, new int[]{60, 1, 15}));
    }

    // ---- 休止符 ----

    @Test
    void restsShowBeats() {
        // 第 2–3 拍的休止不写成二分休止 → 两个四分休止
        assertEquals("q rq rq q", layout(FOUR_FOUR, new int[]{60, 0, 4}, new int[]{62, 12, 4}));
        // 4/4 中附点四分休止跨拍 → 四分 + 八分
        assertEquals("rq re e rh", layout(FOUR_FOUR, new int[]{60, 6, 2}));
        // 第 3–4 拍二分休止
        assertEquals("h rh", layout(FOUR_FOUR, new int[]{60, 0, 8}));
        // 拍内不从拍点开始的休止不跨八分位置：[1,4) → 十六分 + 八分
        assertEquals("s rs re rq rh", layout(FOUR_FOUR, new int[]{60, 0, 1}));
        // 拍点开始的附点八分休止可以
        assertEquals("re. s rq rh", layout(FOUR_FOUR, new int[]{60, 3, 1}));
    }

    @Test
    void wholeBarRestAndFinalPadding() {
        List<Measure> ms = MeasureLayout.layout(sheet(new int[]{60, 32, 4}), TestSheets.grid16(FOUR_FOUR));
        assertEquals("R | R | q rq rh", TestSheets.describe(ms));
        RestEvent r = (RestEvent) ms.get(0).events().get(0);
        assertTrue(r.wholeBarRest());
        assertEquals(Duration.WHOLE, r.duration());
        assertEquals(16, r.length());
        assertTrue(ms.get(2).isFinal());
        assertFalse(ms.get(0).isFinal());
    }

    @Test
    void emptySheetIsOneWholeBarRest() {
        List<Measure> ms = MeasureLayout.layout(sheet(), TestSheets.grid16(THREE_FOUR));
        assertEquals("R", TestSheets.describe(ms));
        assertTrue(ms.get(0).isFinal());
        assertEquals(12, ms.get(0).events().get(0).length());
    }

    @Test
    void everyMeasureSumsToBarLength() {
        List<Measure> ms = MeasureLayout.layout(sheet(new int[]{60, 1, 7}, new int[]{62, 9, 13}, new int[]{64, 23, 3},
                new int[]{65, 30, 9}), TestSheets.grid16(FOUR_FOUR));
        for (Measure m : ms) {
            int pos = 0;
            for (Event e : m.events()) {
                assertEquals(pos, e.start());
                pos += e.length();
            }
            assertEquals(16, pos);
        }
    }

    // ---- 2/4 与 3/4 ----

    @Test
    void twoFour() {
        assertEquals("h | q q~ | q rq", layout(TWO_FOUR, new int[]{60, 0, 8}, new int[]{62, 8, 4}, new int[]{64, 12, 8}));
        assertEquals("e q e", layout(TWO_FOUR, new int[]{60, 0, 2}, new int[]{62, 2, 4}, new int[]{64, 6, 2}));
    }

    @Test
    void threeFour() {
        assertEquals("q h", layout(THREE_FOUR, new int[]{60, 0, 4}, new int[]{62, 4, 8}));
        assertEquals("h.", layout(THREE_FOUR, new int[]{60, 0, 12}));
        assertEquals("rq rq q", layout(THREE_FOUR, new int[]{60, 8, 4}));
        // 八分-二分-八分：从第 1.5 拍开始的二分跨两拍 → 八分连附点四分
        assertEquals("e e~ q. e", layout(THREE_FOUR, new int[]{60, 0, 2}, new int[]{62, 2, 8}, new int[]{64, 10, 2}));
        // 长度 11 从拍点开始：二分 + 附点八分
        assertEquals("h~ e. rs", layout(THREE_FOUR, new int[]{60, 0, 11}));
        assertEquals("q h~ | h rq", layout(THREE_FOUR, new int[]{60, 0, 4}, new int[]{62, 4, 16}));
    }

    // ---- 6/8 ----

    @Test
    void sixEightBasics() {
        assertEquals("q e q e", layout(SIX_EIGHT, new int[]{60, 0, 4}, new int[]{62, 4, 2}, new int[]{64, 6, 4},
                new int[]{65, 10, 2}));
        assertEquals("h.", layout(SIX_EIGHT, new int[]{60, 0, 12}));
        assertEquals("q. q.", layout(SIX_EIGHT, new int[]{60, 0, 6}, new int[]{62, 6, 6}));
    }

    @Test
    void sixEightDoesNotCrossMiddle() {
        assertEquals("q e~ e q", layout(SIX_EIGHT, new int[]{60, 0, 4}, new int[]{62, 4, 4}, new int[]{64, 8, 4}));
        assertEquals("q.~ e. rs re", layout(SIX_EIGHT, new int[]{60, 0, 9}));
    }

    @Test
    void sixEightRests() {
        assertEquals("e re re q.", layout(SIX_EIGHT, new int[]{60, 0, 2}, new int[]{62, 6, 6}));
        assertEquals("rq. q.", layout(SIX_EIGHT, new int[]{60, 6, 6}));
        assertEquals("rq e q.", layout(SIX_EIGHT, new int[]{60, 4, 2}, new int[]{62, 6, 6}));
        assertEquals("q. rq.", layout(SIX_EIGHT, new int[]{60, 0, 6}));
        assertEquals("R | q. q.", layout(SIX_EIGHT, new int[]{60, 12, 6}, new int[]{62, 18, 6}));
    }

    @Test
    void sixEightSixteenthOffsets() {
        assertEquals("rs s~ e. rs q.", layout(SIX_EIGHT, new int[]{60, 1, 4}, new int[]{62, 6, 6}));
    }

    // ---- 量化、和弦、重叠 ----

    @Test
    void chordAndTruncation() {
        List<Measure> ms = MeasureLayout.layout(sheet(new int[]{64, 0, 8}, new int[]{60, 0, 4}, new int[]{60, 0, 4},
                new int[]{67, 4, 12}), TestSheets.grid16(FOUR_FOUR));
        assertEquals("q q~ h", TestSheets.describe(ms));
        NoteEvent chord = (NoteEvent) ms.get(0).events().get(0);
        assertEquals(List.of(60, 64), chord.pitches());
        assertEquals(List.of(0, 1, 2), chord.sourceIndices());
    }

    @Test
    void quantizeToSixteenthsWithOddGrid() {
        // 每四分 6 格：3 格 = 八分；1 格 ≈ 0.67 个十六分 → 1
        SheetData s = sheet(new int[]{60, 0, 3}, new int[]{62, 3, 3}, new int[]{64, 6, 6}, new int[]{65, 12, 1});
        assertEquals("e e q s rs re rq", TestSheets.describe(MeasureLayout.layout(s, new RhythmGrid(6, FOUR_FOUR))));
    }

    @Test
    void zeroLengthAfterQuantizeBecomesSixteenth() {
        SheetData s = sheet(new int[]{60, 0, 1}, new int[]{62, 16, 16});
        assertEquals("s rs re q rh", TestSheets.describe(MeasureLayout.layout(s, new RhythmGrid(16, FOUR_FOUR))));
    }

    @Test
    void splitRulesDirect() {
        assertTrue(MeasureLayout.noteAllowed(0, 12, FOUR_FOUR));
        assertTrue(MeasureLayout.noteAllowed(8, 16, FOUR_FOUR));
        assertFalse(MeasureLayout.noteAllowed(4, 12, FOUR_FOUR));
        assertFalse(MeasureLayout.noteAllowed(4, 16, FOUR_FOUR));
        assertTrue(MeasureLayout.noteAllowed(4, 12, THREE_FOUR));
        assertFalse(MeasureLayout.restAllowed(4, 12, FOUR_FOUR));
        assertTrue(MeasureLayout.restAllowed(0, 8, FOUR_FOUR));
        assertFalse(MeasureLayout.restAllowed(0, 8, THREE_FOUR));
        assertFalse(MeasureLayout.restAllowed(0, 6, FOUR_FOUR));
        assertTrue(MeasureLayout.restAllowed(0, 6, SIX_EIGHT));
        assertFalse(MeasureLayout.restAllowed(2, 6, SIX_EIGHT));
    }
}
