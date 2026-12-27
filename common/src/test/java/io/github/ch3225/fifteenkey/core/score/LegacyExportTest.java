package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.LegacyConverter.LegacySheet;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 新乐谱 → 原版，以及 原版 → 新 → 原版 的往返。音高写 MIDI，按偏移常量换算。 */
class LegacyExportTest {
    private static final int OFF = LegacyConverter.MM_TO_MIDI_OFFSET;

    private static SheetNote n(int midi, int time, int len, int vol) {
        return new SheetNote(midi - OFF, time, len, vol);
    }

    private static SheetNote n(int midi, int time, int len) {
        return n(midi, time, len, 64);
    }

    /** 按 (格, 音高) 排序后构造，与 toLegacy 的输出顺序一致。 */
    private static SheetData sheetData(int bps, int hl, SheetNote... notes) {
        List<SheetNote> l = new ArrayList<>(List.of(notes));
        l.sort(Comparator.comparingInt(SheetNote::time).thenComparingInt(SheetNote::pitch));
        return new SheetData(l, bps, hl);
    }

    private static Score score(TempoMap tempo, Part... parts) {
        return new Score(new ScoreMeta("Song", "", 1), tempo, TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(parts));
    }

    private static Part part(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    private static void assertWarning(LegacyExport ex, String fragment) {
        assertTrue(ex.warnings().stream().anyMatch(w -> w.contains(fragment)),
                () -> "expected '" + fragment + "' in " + ex.warnings());
    }

    /** 附点节奏旋律 + 和弦（同起点的音等长等音量），有奇数格 → 网格为 1 格；推断为每四分 4 格。 */
    private static SheetData melody() {
        return sheetData(8, 16,
                n(60, 0, 2), n(67, 0, 2), n(62, 2, 2), n(64, 4, 3), n(65, 7, 1),
                n(67, 8, 2), n(65, 10, 2), n(64, 12, 3), n(62, 15, 1),
                n(60, 16, 2), n(62, 18, 2), n(64, 20, 2, 90), n(62, 22, 2),
                n(55, 24, 8), n(60, 24, 8));
    }

    @Test
    void oldToNewToOldIsIdentical() {
        SheetData orig = melody();
        ConversionResult r = LegacyConverter.convert(List.of(new LegacySheet(orig, 5, "Melody")));
        assertEquals(List.of(), r.warnings());
        LegacyExport auto = LegacyConverter.toLegacy(r.score(), 0, 0);
        assertEquals(orig, auto.sheet());
        assertEquals(5, auto.prevInstrument());
        assertEquals("Melody", auto.title());
        assertEquals(List.of(), auto.warnings());
        LegacyExport fixed = LegacyConverter.toLegacy(r.score(), 0, 8);
        assertEquals(orig, fixed.sheet());
        assertEquals(List.of(), fixed.warnings());
    }

    @Test
    void mergedSheetsRoundTripWithSharedBps() {
        SheetData lead = melody();
        SheetData bass = sheetData(8, 16, n(36, 0, 8), n(43, 8, 8), n(41, 16, 8), n(36, 24, 8));
        assertTrue(LegacyConverter.canMerge(List.of(lead, bass)));
        ConversionResult r = LegacyConverter.convert(List.of(
                new LegacySheet(lead, 1, "Lead"), new LegacySheet(bass, 9, "Bass")));
        assertEquals(List.of(), r.warnings());
        for (int bps : new int[]{0, 8}) {
            LegacyExport a = LegacyConverter.toLegacy(r.score(), 0, bps);
            LegacyExport b = LegacyConverter.toLegacy(r.score(), 1, bps);
            assertEquals(lead, a.sheet(), "bps " + bps);
            // 自动模式按全曲网格选 bps：只有二分音符的低音声部也是 bps 8，可以再合并
            assertEquals(bass, b.sheet(), "bps " + bps);
            assertEquals(9, b.prevInstrument());
            assertEquals("Bass", b.title());
            assertTrue(LegacyConverter.canMerge(List.of(a.sheet(), b.sheet())));
        }
    }

    @Test
    void coarserGridNeedsExplicitBpsForIdentity() {
        SheetData even = sheetData(8, 16, n(60, 0, 2), n(62, 2, 2), n(64, 4, 4), n(65, 8, 8));
        ConversionResult r = LegacyConverter.convert(List.of(new LegacySheet(even, 0, "")));
        assertEquals(even, LegacyConverter.toLegacy(r.score(), 0, 8).sheet());
        // 自动：最细只到八分音符 → bps 4，每格一个八分，实际时间不变
        LegacyExport auto = LegacyConverter.toLegacy(r.score(), 0, 0);
        assertEquals(sheetData(4, 8, n(60, 0, 1), n(62, 1, 1), n(64, 2, 2), n(65, 4, 4)), auto.sheet());
        assertEquals(List.of(), auto.warnings());
    }

    @Test
    void tiesMergeAndChordsSplit() {
        Part p = new Part("Piano", 3, StaffType.GRAND, List.of(
                new Voice(0, List.of(
                        new ChordEvent(0, 480, List.of(new NotePitch(72, null, true, null), NotePitch.of(76)), 100, null, null),
                        new ChordEvent(480, 480, List.of(NotePitch.of(72)), 50, null, null))),
                new Voice(1, List.of(ChordEvent.of(0, 960, 70, 48, 55)))));
        LegacyExport ex = LegacyConverter.toLegacy(score(TempoMap.constant(12000), p), 0, 8);
        assertEquals(sheetData(8, 16, n(48, 0, 8, 70), n(55, 0, 8, 70), n(72, 0, 8, 100), n(76, 0, 4, 100)), ex.sheet());
        assertEquals(List.of(), ex.warnings());
        assertEquals(3, ex.prevInstrument());
        assertEquals("Piano", ex.title());
    }

    @Test
    void autoBpsKeepsTripletsExact() {
        Tuplet t = new Tuplet(3, 2, 0);
        Part p = part(new ChordEvent(0, 160, List.of(NotePitch.of(60)), 80, t, null),
                new ChordEvent(160, 160, List.of(NotePitch.of(62)), 80, t, null),
                new ChordEvent(320, 160, List.of(NotePitch.of(64)), 80, t, null),
                ChordEvent.of(480, 480, 80, 65));
        Score s = score(TempoMap.constant(12000), p);
        LegacyExport auto = LegacyConverter.toLegacy(s, 0, 0);
        // 1 格 = 160 tick（八分三连音）→ 120 bpm 下 bps 6
        assertEquals(sheetData(6, 12, n(60, 0, 1, 80), n(62, 1, 1, 80), n(64, 2, 1, 80), n(65, 3, 3, 80)), auto.sheet());
        assertEquals(List.of(), auto.warnings());
        // bps 8：1 格 = 120 tick，三连音不在格上
        LegacyExport fixed = LegacyConverter.toLegacy(s, 0, 8);
        assertWarning(fixed, "3 tuplet notes are not on the slot grid");
        assertWarning(fixed, "3 notes are not on the slot grid; positions rounded");
        assertEquals(8, fixed.sheet().bps());
    }

    @Test
    void unrepresentableInformationIsReported() {
        TempoMap tm = TempoMap.builder().point(0, 12000).ramp(1920, 3840, 12000, 6000).build();
        Part p = new Part("", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                new ChordEvent(0, 480, List.of(new NotePitch(60, null, false,
                        new Glissando(64, Glissando.Type.STRAIGHT))), 80, null, null)))),
                List.of(new DynamicMark(0, Dynamic.F)), List.of());
        Score s = new Score(new ScoreMeta("Song", "", 1), tm, new TimeSigMap(List.of(
                new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(1, 3, 4))), KeySigMap.C_MAJOR, List.of(p));
        LegacyExport ex = LegacyConverter.toLegacy(s, 0, 8);
        assertEquals("Song", ex.title()); // 声部名为空时用乐谱标题
        assertEquals(sheetData(8, 16, n(60, 0, 4, 80)), ex.sheet());
        assertWarning(ex, "tempo changes cannot be stored in old sheets; using 120.00 bpm");
        assertWarning(ex, "time signature changes cannot be stored");
        assertWarning(ex, "1 glissandi dropped");
        assertWarning(ex, "dynamic marks and hairpins are not exported");
        assertEquals(4, ex.warnings().size());
    }

    @Test
    void rangeLengthTimeAndDuplicatesHandled() {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(
                new Voice(0, List.of(ChordEvent.of(0, 480, 80, 10, 60, 120),
                        ChordEvent.of(480, 200 * 120, 80, 62),
                        ChordEvent.of(40000 * 120, 480, 80, 64))),
                new Voice(0, List.of(ChordEvent.of(0, 960, 90, 60)))));
        LegacyExport ex = LegacyConverter.toLegacy(score(TempoMap.constant(12000), p), 0, 8);
        assertEquals(sheetData(8, 16, n(60, 0, 8, 90), n(62, 4, 127, 80)), ex.sheet());
        assertEquals(List.of(
                "2 notes outside the Music Maker range (MIDI " + (LegacyConverter.MM_MIN_NOTE + OFF) + ".."
                        + (LegacyConverter.MM_MAX_NOTE + OFF) + ") dropped",
                "1 notes starting after slot 32767 dropped",
                "1 notes longer than 127 slots shortened to 127",
                "1 notes with the same slot and pitch merged (longest kept)"), ex.warnings());
    }

    @Test
    void autoBpsPrefersExactTempo() {
        Part p = part(ChordEvent.of(0, 480, 80, 60), ChordEvent.of(480, 480, 80, 62));
        // 100 bpm 的四分音符：k = 3 时 bps 正好为 5（1 格 = 1/3 拍）
        LegacyExport ex = LegacyConverter.toLegacy(score(TempoMap.constant(10000), p), 0, 0);
        assertEquals(sheetData(5, 12, n(60, 0, 3, 80), n(62, 3, 3, 80)), ex.sheet());
        assertEquals(List.of(), ex.warnings());
        // 97 bpm：50 以内没有整数 bps → 取误差最小的（k = 13：21.0167 → 21）并提示实际速度
        LegacyExport odd = LegacyConverter.toLegacy(score(TempoMap.constant(9700), p), 0, 0);
        assertEquals(21, odd.sheet().bps());
        assertEquals(List.of(n(60, 0, 13, 80), n(62, 13, 13, 80)), odd.sheet().notes());
        assertEquals(1, odd.warnings().size());
        assertTrue(odd.warnings().get(0).contains("plays at 96.92 bpm"), odd.warnings().get(0));
    }

    @Test
    void tooFineGridFallsBackToFiftyBps() {
        Part p = part(ChordEvent.of(1, 1, 80, 60), ChordEvent.of(3, 1, 80, 62));
        LegacyExport ex = LegacyConverter.toLegacy(score(TempoMap.constant(12000), p), 0, 0);
        assertEquals(50, ex.sheet().bps());
        assertWarning(ex, "finer than 50 slots per second");
        assertWarning(ex, "not on the slot grid");
    }

    @Test
    void emptyPartAndInvalidArguments() {
        LegacyExport ex = LegacyConverter.toLegacy(
                score(TempoMap.constant(12000), new Part("x", 2, StaffType.SINGLE_TREBLE, List.of())), 0, 0);
        assertEquals(new SheetData(List.of(), 8, 16), ex.sheet());
        assertEquals(2, ex.prevInstrument());
        Score s = score(TempoMap.constant(12000), part(ChordEvent.of(0, 480, 80, 60)));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.toLegacy(s, 0, 51));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.toLegacy(s, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.toLegacy(s, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.toLegacy(s, -1, 0));
    }
}
