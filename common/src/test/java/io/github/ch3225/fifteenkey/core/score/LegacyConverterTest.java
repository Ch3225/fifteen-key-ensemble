package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.LegacyConverter.LegacySheet;
import io.github.ch3225.fifteenkey.core.sheet.RhythmGrid;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import io.github.ch3225.fifteenkey.core.sheet.TimeSignature;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** 原版 → 新乐谱。音符写成 {MIDI, 格, 长度[, 音量]}，按偏移常量换算成 MM 音高。 */
class LegacyConverterTest {
    private static final int OFF = LegacyConverter.MM_TO_MIDI_OFFSET;

    static LegacySheet sheet(int bps, int hl, int ins, String title, int[]... notes) {
        List<SheetNote> list = new ArrayList<>();
        for (int[] n : notes) list.add(new SheetNote(n[0] - OFF, n[1], n[2], n.length > 3 ? n[3] : 64));
        return new LegacySheet(new SheetData(list, bps, hl), ins, title);
    }

    static LegacySheet sheet(int bps, int[]... notes) {
        return sheet(bps, 12, 0, "", notes);
    }

    static List<ChordEvent> chords(Voice v) {
        List<ChordEvent> out = new ArrayList<>();
        for (Event e : v.events()) out.add((ChordEvent) e);
        return out;
    }

    static List<ChordEvent> chords(Score s, int part, int voice) {
        return chords(s.parts().get(part).voices().get(voice));
    }

    @Test
    void singleSheetMelody() {
        LegacySheet s = sheet(8, 12, 5, "Melody",
                new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 2}, new int[]{65, 6, 2},
                new int[]{67, 8, 4}, new int[]{67, 12, 4},
                new int[]{69, 16, 2}, new int[]{69, 18, 2}, new int[]{69, 20, 2}, new int[]{69, 22, 2},
                new int[]{67, 24, 8});
        ConversionResult r = LegacyConverter.convert(List.of(s));
        Score sc = r.score();
        assertEquals(List.of(), r.warnings());
        assertEquals(List.of(), sc.validate());
        assertEquals("Melody", sc.meta().title());
        assertEquals(List.of(new TempoMap.Point(0, 12000)), sc.tempo().points()); // bps 8、每四分 4 格 → 120 bpm
        assertEquals(List.of(new TimeSigMap.Change(0, 4, 4)), sc.timeSigs().changes());
        assertEquals(0, sc.keySigs().fifthsAt(0));
        Part p = sc.parts().get(0);
        assertEquals("Melody", p.name());
        assertEquals(5, p.defaultInstrument());
        assertEquals(StaffType.SINGLE_TREBLE, p.staffType());
        assertEquals(1, p.voices().size());
        List<ChordEvent> cs = chords(p.voices().get(0));
        assertEquals(11, cs.size());
        assertEquals(ChordEvent.of(0, 240, 64, 60), cs.get(0));
        assertEquals(ChordEvent.of(2880, 960, 64, 67), cs.get(10));
        // 实际时间与原谱一致：格 / bps
        for (int i = 0; i < s.data().notes().size(); i++) {
            SheetNote n = s.data().notes().get(i);
            assertEquals(n.time() / 8.0, sc.tempo().secondsAt(cs.get(i).tick()), 1e-12);
            assertEquals((n.time() + n.length()) / 8.0, sc.tempo().secondsAt(cs.get(i).endTick()), 1e-12);
        }
    }

    @Test
    void pitchOffsetIsANamedConstant() {
        // 见 MM_TO_MIDI_OFFSET 的说明：Music Maker 的 note 编号即 MIDI 编号（待游戏内核对）
        assertEquals(0, LegacyConverter.MM_TO_MIDI_OFFSET);
        SheetData d = new SheetData(List.of(new SheetNote(60, 0, 4, 64)), 8, 12);
        Score sc = LegacyConverter.convert(List.of(new LegacySheet(d, 0, ""))).score();
        assertEquals(60 + OFF, chords(sc, 0, 0).get(0).pitches().get(0).midi());
    }

    @Test
    void sameStartNotesMergeIntoChord() {
        LegacySheet s = sheet(8, new int[]{60, 0, 4, 50}, new int[]{64, 0, 2, 90}, new int[]{67, 0, 4, 70},
                new int[]{64, 0, 2, 60}, new int[]{62, 4, 4});
        ConversionResult r = LegacyConverter.convert(List.of(s), 4);
        List<ChordEvent> cs = chords(r.score(), 0, 0);
        assertEquals(2, cs.size());
        assertEquals(ChordEvent.of(0, 480, 90, 60, 64, 67), cs.get(0)); // 最长时长、最大力度、去重
        assertEquals(ChordEvent.of(480, 480, 64, 62), cs.get(1));
        assertEquals(List.of(), r.warnings());
    }

    @Test
    void overlappingNotesAreShortenedWithWarning() {
        LegacySheet s = sheet(8, new int[]{60, 0, 8}, new int[]{62, 4, 4});
        ConversionResult r = LegacyConverter.convert(List.of(s), 4);
        List<ChordEvent> cs = chords(r.score(), 0, 0);
        assertEquals(ChordEvent.of(0, 480, 64, 60), cs.get(0));
        assertEquals(ChordEvent.of(480, 480, 64, 62), cs.get(1));
        assertEquals(List.of("sheet 1: 1 notes shortened at the next onset to keep a single voice line"), r.warnings());
        assertEquals(List.of(), r.score().validate());
    }

    @Test
    void waltzGetsThreeFourFromHighlight() {
        LegacySheet s = sheet(6, 6, 0, "",
                new int[]{60, 0, 4}, new int[]{64, 4, 2},
                new int[]{67, 6, 2}, new int[]{67, 8, 2}, new int[]{64, 10, 2},
                new int[]{62, 12, 4}, new int[]{59, 16, 2},
                new int[]{60, 18, 6});
        Score sc = LegacyConverter.convert(List.of(s)).score();
        assertEquals(List.of(new TimeSigMap.Change(0, 3, 4)), sc.timeSigs().changes());
        assertEquals(18000, sc.tempo().initialBpm100()); // 60 × 6 / 2
        assertEquals(ChordEvent.of(0, 960, 64, 60), chords(sc, 0, 0).get(0));
        assertEquals(ChordEvent.of(4320, 1440, 64, 60), chords(sc, 0, 0).get(7));
    }

    @Test
    void slotsPerBeatCanBeOverridden() {
        LegacySheet s = sheet(8, new int[]{60, 0, 2}, new int[]{62, 2, 2});
        Score sc = LegacyConverter.convert(List.of(s), 2).score();
        assertEquals(24000, sc.tempo().initialBpm100());
        assertEquals(List.of(ChordEvent.of(0, 480, 64, 60), ChordEvent.of(480, 480, 64, 62)), chords(sc, 0, 0));
    }

    @Test
    void slotsPerBeatNotDividingPpqRoundsTicks() {
        LegacySheet s = sheet(7, new int[]{60, 0, 1}, new int[]{62, 1, 1}, new int[]{64, 2, 5}, new int[]{65, 7, 7});
        ConversionResult r = LegacyConverter.convert(List.of(s), new RhythmGrid(7, TimeSignature.FOUR_FOUR));
        assertEquals(6000, r.score().tempo().initialBpm100());
        assertEquals(List.of(ChordEvent.of(0, 69, 64, 60), ChordEvent.of(69, 68, 64, 62),
                ChordEvent.of(137, 343, 64, 64), ChordEvent.of(480, 480, 64, 65)), chords(r.score(), 0, 0));
        assertEquals(List.of("slotsPerBeat 7 does not divide PPQ 480; positions rounded to the nearest tick"),
                r.warnings());
    }

    @Test
    void nonIntegerTempoIsRoundedWithWarning() {
        LegacySheet s = sheet(7, new int[]{60, 0, 32});
        ConversionResult r = LegacyConverter.convert(List.of(s), new RhythmGrid(32, TimeSignature.FOUR_FOUR));
        assertEquals(1313, r.score().tempo().initialBpm100()); // 6000 × 7 / 32 = 1312.5
        assertEquals(1, r.warnings().size());
        assertTrue(r.warnings().get(0).startsWith("tempo 13.1250 bpm rounded to 13.13 bpm"), r.warnings().get(0));
        assertEquals(ChordEvent.of(0, 480, 64, 60), chords(r.score(), 0, 0).get(0));
    }

    @Test
    void twoSheetsWithSameBps() {
        LegacySheet a = sheet(8, 12, 3, "Lead", new int[]{72, 0, 2}, new int[]{74, 2, 2}, new int[]{76, 4, 4});
        LegacySheet b = sheet(8, 12, 7, "Bass", new int[]{48, 0, 8});
        assertTrue(LegacyConverter.canMerge(List.of(a.data(), b.data())));
        ConversionResult r = LegacyConverter.convert(List.of(a, b), 4);
        assertEquals(List.of(), r.warnings());
        Score sc = r.score();
        assertEquals(2, sc.parts().size());
        assertEquals("Lead", sc.meta().title());
        assertEquals(3, sc.parts().get(0).defaultInstrument());
        assertEquals(StaffType.SINGLE_TREBLE, sc.parts().get(0).staffType());
        assertEquals(7, sc.parts().get(1).defaultInstrument());
        assertEquals("Bass", sc.parts().get(1).name());
        assertEquals(StaffType.SINGLE_BASS, sc.parts().get(1).staffType());
        assertEquals(List.of(ChordEvent.of(0, 960, 64, 48)), chords(sc, 1, 0));
        assertEquals(ChordEvent.of(480, 480, 64, 76), chords(sc, 0, 0).get(2));
    }

    @Test
    void canMergeRequiresSameBps() {
        SheetData x8 = new SheetData(List.of(), 8, 12);
        SheetData y8 = new SheetData(List.of(new SheetNote(60, 0, 1, 64)), 8, 6);
        SheetData z7 = new SheetData(List.of(), 7, 12);
        assertFalse(LegacyConverter.canMerge(List.of()));
        assertTrue(LegacyConverter.canMerge(List.of(x8)));
        assertTrue(LegacyConverter.canMerge(List.of(x8, y8)));
        assertFalse(LegacyConverter.canMerge(List.of(x8, y8, z7)));
    }

    @Test
    void mergeableSheetsShareOneInferredGrid() {
        // A 单独推断：最常见间隔 4 格当八分 → 每四分 8 格
        LegacySheet a = sheet(8, new int[]{60, 0, 4}, new int[]{62, 4, 4}, new int[]{64, 8, 4}, new int[]{65, 12, 4});
        int[][] fast = new int[8][];
        for (int i = 0; i < 8; i++) fast[i] = new int[]{48 + i, i, 1};
        LegacySheet b = sheet(8, fast);
        assertEquals(8, LegacyConverter.inferGrid(List.of(a.data())).slotsPerBeat());
        // 合在一起：最常见间隔 1 格 → 每四分 2 格，两个声部用同一网格
        assertEquals(2, LegacyConverter.inferGrid(List.of(a.data(), b.data())).slotsPerBeat());
        Score merged = LegacyConverter.convert(List.of(a, b)).score();
        assertEquals(ChordEvent.of(0, 960, 64, 60), chords(merged, 0, 0).get(0));
        assertEquals(ChordEvent.of(240, 240, 64, 49), chords(merged, 1, 0).get(1));
        assertEquals(24000, merged.tempo().initialBpm100());
        // bps 不同则不能合并推断，只用第一张
        LegacySheet b16 = new LegacySheet(new SheetData(b.data().notes(), 16, 12), 0, "");
        assertEquals(8, LegacyConverter.inferGrid(List.of(a.data(), b16.data())).slotsPerBeat());
        Score separate = LegacyConverter.convert(List.of(a, b16)).score();
        assertEquals(ChordEvent.of(0, 240, 64, 60), chords(separate, 0, 0).get(0));
        assertEquals(ChordEvent.of(30, 30, 64, 49), chords(separate, 1, 0).get(1)); // 1 格 = 8×480/(16×8) = 30 tick
    }

    @Test
    void differentBpsExactPositionsStayLossless() {
        LegacySheet a = sheet(8, new int[]{60, 0, 2}, new int[]{62, 2, 2}, new int[]{64, 4, 4});
        LegacySheet b = sheet(16, new int[]{48, 0, 2}, new int[]{52, 2, 2}, new int[]{55, 4, 4});
        assertFalse(LegacyConverter.canMerge(List.of(a.data(), b.data())));
        ConversionResult r = LegacyConverter.convert(List.of(a, b), 4);
        assertEquals(List.of(), r.warnings());
        List<ChordEvent> cs = chords(r.score(), 1, 0);
        assertEquals(List.of(ChordEvent.of(0, 120, 64, 48), ChordEvent.of(120, 120, 64, 52),
                ChordEvent.of(240, 240, 64, 55)), cs);
        for (int i = 0; i < 3; i++) {
            SheetNote n = b.data().notes().get(i);
            assertEquals(n.time() / 16.0, r.score().tempo().secondsAt(cs.get(i).tick()), 1e-12);
        }
    }

    @Test
    void differentBpsQuantizedToSixteenthsWithWarnings() {
        LegacySheet a = sheet(8, new int[]{60, 0, 4});
        // bps 25：格 3 → 115.2 tick（移 5 ms）、格 26 → 998.4 tick（移 40 ms）、格 50 → 1920（精确）
        LegacySheet b = sheet(25, new int[]{48, 3, 10}, new int[]{50, 26, 10}, new int[]{52, 50, 10});
        ConversionResult r = LegacyConverter.convert(List.of(a, b), 4);
        assertEquals(List.of(ChordEvent.of(120, 360, 64, 48), ChordEvent.of(960, 480, 64, 50),
                ChordEvent.of(1920, 360, 64, 52)), chords(r.score(), 1, 0));
        assertEquals(List.of(
                "sheet 2 (bps 25 vs reference 8): positions quantized to 1/16 notes;"
                        + " 1 notes moved more than 10 ms (max 40.0 ms)",
                "sheet 2 note 1 (pitch " + (50 - OFF) + ", slot 26): moved 40.0 ms"), r.warnings());
    }

    @Test
    void movedNoteDetailsAreCapped() {
        int[][] notes = new int[30][];
        for (int i = 0; i < 30; i++) notes[i] = new int[]{60, 1 + 7 * i, 1}; // bps 7：每个都偏离十六分网格
        LegacySheet a = sheet(8, new int[]{60, 0, 4});
        ConversionResult r = LegacyConverter.convert(List.of(a, sheet(7, notes)), 4);
        long details = r.warnings().stream().filter(w -> w.contains(": moved ")).count();
        assertEquals(LegacyConverter.MAX_DETAIL_WARNINGS, details);
        assertTrue(r.warnings().get(0).contains("30 notes moved more than 10 ms"), r.warnings().get(0));
        assertEquals("sheet 2: 10 more moved notes not listed", r.warnings().get(r.warnings().size() - 1));
    }

    @Test
    void aMelodyOverABassIsWrittenOnTwoStaves() {
        // 一张乐谱里写了两只手：旋律四分音符 C5 D5 E5 D5，低音二分音符 C3 G2。不按音高切，按层分（决策 #52）
        LegacySheet s = sheet(8, new int[]{72, 0, 4}, new int[]{74, 4, 4}, new int[]{76, 8, 4}, new int[]{74, 12, 4},
                new int[]{48, 0, 8}, new int[]{43, 8, 8});
        Score sc = LegacyConverter.convert(List.of(s), 4).score();
        Part p = sc.parts().get(0);
        assertEquals(StaffType.GRAND, p.staffType());
        assertEquals(2, p.voices().size());
        assertEquals(0, p.voices().get(0).staff());
        assertEquals(1, p.voices().get(1).staff());
        assertEquals(List.of(ChordEvent.of(0, 480, 64, 72), ChordEvent.of(480, 480, 64, 74), ChordEvent.of(960, 480, 64, 76),
                ChordEvent.of(1440, 480, 64, 74)), chords(p.voices().get(0)));
        assertEquals(List.of(ChordEvent.of(0, 960, 64, 48), ChordEvent.of(960, 960, 64, 43)), chords(p.voices().get(1)));
        assertEquals(List.of(), sc.validate());
    }

    @Test
    void aSingleLineStaysOnOneStaffHoweverWide() {
        // 一条从 C2 爬到 E5 的分解和弦，跨过中央 C、超过两个八度：以前会用大谱表、在中央 C 把它切开；现在是一行
        LegacySheet s = sheet(8, new int[]{36, 0, 2}, new int[]{43, 2, 2}, new int[]{52, 4, 2}, new int[]{60, 6, 2},
                new int[]{64, 8, 2}, new int[]{72, 10, 2}, new int[]{76, 12, 2});
        Part p = LegacyConverter.convert(List.of(s), 4).score().parts().get(0);
        assertEquals(StaffType.SINGLE_TREBLE, p.staffType()); // 中位数是中央 C
        assertEquals(1, p.voices().size());
        assertEquals(7, chords(p.voices().get(0)).size());
    }

    @Test
    void aLineWithALegatoOverlapStaysOnOneStaff() {
        // 一条旋律跳到低处再回来，第三个音拖长一格盖住了下一个音的开头（画谱时常见）：还是一行，不是“旋律 + 低音”
        for (int longer : new int[]{0, 1}) {
            LegacySheet s = sheet(8, new int[]{72, 0, 2}, new int[]{74, 2, 2}, new int[]{76, 4, 2 + longer}, new int[]{55, 6, 2},
                    new int[]{57, 8, 2}, new int[]{59, 10, 2}, new int[]{72, 12, 2}, new int[]{74, 14, 2});
            Part p = LegacyConverter.convert(List.of(s), 4).score().parts().get(0);
            assertEquals(StaffType.SINGLE_TREBLE, p.staffType(), "third note " + longer + " longer");
        }
    }

    @Test
    void staffTypeChoice() {
        assertEquals(StaffType.SINGLE_TREBLE, LegacyConverter.chooseStaffType(List.of(60, 62, 64)));
        assertEquals(StaffType.SINGLE_BASS, LegacyConverter.chooseStaffType(List.of(40, 45, 50)));
        assertEquals(StaffType.SINGLE_TREBLE, LegacyConverter.chooseStaffType(List.of(59, 61))); // 中位数 60
        assertEquals(StaffType.SINGLE_BASS, LegacyConverter.chooseStaffType(List.of(58, 61)));   // 59.5
        assertEquals(StaffType.SINGLE_TREBLE, LegacyConverter.chooseStaffType(List.of(60, 96))); // 宽但不跨中央 C
        assertEquals(StaffType.SINGLE_BASS, LegacyConverter.chooseStaffType(List.of(35, 60)));   // 音域再宽，这里也只在高音、低音里选
        assertEquals(StaffType.SINGLE_BASS, LegacyConverter.chooseStaffType(List.of(36, 60)));
        assertEquals(StaffType.SINGLE_TREBLE, LegacyConverter.chooseStaffType(List.of()));
    }

    @Test
    void keySignatureInference() {
        assertEquals(0, LegacyConverter.inferFifths(List.of(60, 62, 64, 65, 67, 69, 71)));
        assertEquals(1, LegacyConverter.inferFifths(List.of(67, 69, 71, 72, 74, 76, 78)));  // G（F#）
        assertEquals(2, LegacyConverter.inferFifths(List.of(62, 64, 66, 67, 69, 71, 73)));  // D
        assertEquals(-1, LegacyConverter.inferFifths(List.of(65, 67, 69, 70, 72, 74, 76))); // F（Bb）
        assertEquals(-3, LegacyConverter.inferFifths(List.of(63, 65, 67, 68, 70, 72, 74))); // Eb
        assertEquals(0, LegacyConverter.inferFifths(List.of(60, 62, 64, 67, 69)));          // 五声：C/G/F 并列取 C
        assertEquals(0, LegacyConverter.inferFifths(List.of()));
        LegacySheet g = sheet(8, new int[]{67, 0, 2}, new int[]{69, 2, 2}, new int[]{71, 4, 2}, new int[]{72, 6, 2},
                new int[]{74, 8, 2}, new int[]{76, 10, 2}, new int[]{78, 12, 2}, new int[]{79, 14, 2});
        assertEquals(1, LegacyConverter.convert(List.of(g)).score().keySigs().fifthsAt(0));
    }

    @Test
    void clampsAndBadInstrumentAreReported() {
        SheetData d = new SheetData(List.of(new SheetNote(200, 0, 4, 200), new SheetNote(60 - OFF, 4, 4, 64)), 8, 12);
        ConversionResult r = LegacyConverter.convert(List.of(new LegacySheet(d, -1, null)), 4);
        Part p = r.score().parts().get(0);
        assertEquals("", p.name()); // 没标题的乐谱不替作者起名字
        assertEquals(0, p.defaultInstrument());
        assertEquals("", r.score().meta().title());
        assertEquals(ChordEvent.of(0, 480, 127, 127), chords(p.voices().get(0)).get(0));
        assertTrue(r.warnings().contains("sheet 1: 1 notes outside MIDI 0..127 clamped"), r.warnings().toString());
        assertTrue(r.warnings().contains("sheet 1: invalid instrument -1, using 0"), r.warnings().toString());
    }

    @Test
    void invalidInputRejected() {
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.convert(List.of()));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.convert(List.of(), 4));
        assertThrows(IllegalArgumentException.class,
                () -> LegacyConverter.convert(List.of(new LegacySheet(new SheetData(List.of(), 0, 12), 0, ""))));
        assertThrows(IllegalArgumentException.class, () -> LegacyConverter.inferGrid(List.of()));
    }

    @Test
    void messyRandomSheetsAlwaysProduceValidScores() {
        for (int seed = 0; seed < 60; seed++) {
            Random rnd = new Random(seed);
            List<LegacySheet> sheets = new ArrayList<>();
            int bps = 1 + rnd.nextInt(50);
            for (int s = 1 + rnd.nextInt(4); s > 0; s--) {
                List<SheetNote> notes = new ArrayList<>();
                for (int i = rnd.nextInt(80); i > 0; i--) {
                    notes.add(new SheetNote(LegacyConverter.MM_MIN_NOTE + rnd.nextInt(96), rnd.nextInt(300),
                            1 + rnd.nextInt(20), rnd.nextInt(128)));
                }
                int sheetBps = rnd.nextInt(4) == 0 ? 1 + rnd.nextInt(50) : bps;
                sheets.add(new LegacySheet(new SheetData(notes, sheetBps, rnd.nextInt(20)), rnd.nextInt(16), "s" + s));
            }
            ConversionResult r = LegacyConverter.convert(sheets);
            assertEquals(List.of(), r.score().validate(), "seed " + seed);
            assertEquals(sheets.size(), r.score().parts().size());
        }
    }
}
