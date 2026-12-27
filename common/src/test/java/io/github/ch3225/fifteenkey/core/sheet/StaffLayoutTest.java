package io.github.ch3225.fifteenkey.core.sheet;

import static io.github.ch3225.fifteenkey.core.sheet.TestSheets.sheet;
import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.sheet.StaffLayout.Clef;
import io.github.ch3225.fifteenkey.core.sheet.StaffLayout.StaffMode;
import io.github.ch3225.fifteenkey.core.sheet.StaffLayout.Stem;
import java.util.List;
import org.junit.jupiter.api.Test;

class StaffLayoutTest {
    private static StaffLayout.Score score(int tonic, int[]... notes) {
        return StaffLayout.layout(sheet(notes), TestSheets.grid16(TimeSignature.FOUR_FOUR), tonic);
    }

    private static StaffLayout.StaffNote note(StaffLayout.Score s, int measure, int event, int idx) {
        return s.staves().get(0).measures().get(measure).events().get(event).notes().get(idx);
    }

    // ---- 调号 ----

    @Test
    void keySignatureFifths() {
        int[] expect = {0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5};
        for (int pc = 0; pc < 12; pc++) assertEquals(expect[pc], KeySignature.forMajorTonic(pc).fifths());
        assertEquals("F#", KeySignature.forMajorTonic(6).tonicName());
        assertEquals("Db", KeySignature.forMajorTonic(1).tonicName());
    }

    @Test
    void keySignaturePositions() {
        assertEquals(List.of(8, 5), KeySignature.forMajorTonic(2).positions(Clef.TREBLE)); // D: F# C#
        assertEquals(List.of(8, 5, 9, 6, 3, 7), KeySignature.forMajorTonic(6).positions(Clef.TREBLE));
        assertEquals(List.of(4, 7, 3), KeySignature.forMajorTonic(3).positions(Clef.TREBLE)); // Eb: Bb Eb Ab
        assertEquals(List.of(2, 5), KeySignature.forMajorTonic(10).positions(Clef.BASS)); // Bb: Bb2 Eb3
        assertEquals(List.of(6, 3, 7), KeySignature.forMajorTonic(9).positions(Clef.BASS)); // A: F# C# G#
        StaffLayout.Score s = score(4, new int[]{76, 0, 4});
        assertEquals(4, s.staves().get(0).keySignature().size());
        assertEquals(Accidental.SHARP, s.staves().get(0).keySignature().get(0).accidental());
    }

    // ---- 拼写 ----

    @Test
    void spelling() {
        assertEquals("F#4", SpelledPitch.spell(66, KeySignature.forMajorTonic(2)).name());
        assertEquals("Bb4", SpelledPitch.spell(70, KeySignature.forMajorTonic(5)).name());
        assertEquals("E#4", SpelledPitch.spell(65, KeySignature.forMajorTonic(6)).name());
        assertEquals("G4", SpelledPitch.spell(67, KeySignature.forMajorTonic(6)).name());
        assertEquals("C#5", SpelledPitch.spell(73, KeySignature.forMajorTonic(0)).name());
        assertEquals("Gb4", SpelledPitch.spell(66, KeySignature.forMajorTonic(10)).name());
        assertEquals("B4", SpelledPitch.spell(71, KeySignature.forMajorTonic(5)).name());
        assertEquals("Cb5", SpelledPitch.spell(71, new KeySignature(-7)).name()); // 调内音按调号
        assertEquals("C4", SpelledPitch.spell(60, KeySignature.forMajorTonic(0)).name());
    }

    @Test
    void diatonicNotesNeedNoAccidental() {
        StaffLayout.Score s = score(2, new int[]{66, 0, 4}, new int[]{73, 4, 4});
        assertEquals(Accidental.NONE, note(s, 0, 0, 0).accidental());
        assertEquals(Accidental.NONE, note(s, 0, 1, 0).accidental());
    }

    @Test
    void naturalAgainstKeySignature() {
        // F 大调中的 B 本位
        StaffLayout.Score s = score(5, new int[]{71, 0, 4}, new int[]{70, 4, 4});
        assertEquals(Accidental.NATURAL, note(s, 0, 0, 0).accidental());
        assertEquals(Accidental.FLAT, note(s, 0, 1, 0).accidental()); // 同小节回到 Bb 需重新标降号
    }

    @Test
    void accidentalsWithinMeasure() {
        StaffLayout.Score s = score(0, new int[]{73, 0, 4}, new int[]{73, 4, 4}, new int[]{72, 8, 4},
                new int[]{61, 12, 4}, new int[]{73, 16, 4});
        assertEquals(Accidental.SHARP, note(s, 0, 0, 0).accidental());
        assertEquals(Accidental.NONE, note(s, 0, 1, 0).accidental());
        assertEquals(Accidental.NATURAL, note(s, 0, 2, 0).accidental());
        assertEquals(Accidental.SHARP, note(s, 0, 3, 0).accidental()); // 其他八度单独计
        assertEquals(Accidental.SHARP, note(s, 1, 0, 0).accidental()); // 新小节重新标
    }

    @Test
    void tiedNoteCarriesAccidental() {
        StaffLayout.Score s = score(0, new int[]{73, 12, 8}, new int[]{73, 20, 4});
        assertEquals(Accidental.SHARP, note(s, 0, 2, 0).accidental());
        assertEquals(Accidental.NONE, note(s, 1, 0, 0).accidental());
        assertEquals(Accidental.SHARP, note(s, 1, 1, 0).accidental()); // 连音后同小节再出现需重新标
    }

    // ---- 位置、加线、符干 ----

    @Test
    void positionsAndLedgerLines() {
        StaffLayout.Score s = score(0, new int[]{60, 0, 4}, new int[]{64, 4, 4}, new int[]{81, 8, 4}, new int[]{84, 12, 4},
                new int[]{59, 16, 4});
        assertEquals(-2, note(s, 0, 0, 0).position());
        assertEquals(1, note(s, 0, 0, 0).ledgerLines());
        assertEquals(0, note(s, 0, 1, 0).position());
        assertEquals(0, note(s, 0, 1, 0).ledgerLines());
        assertEquals(10, note(s, 0, 2, 0).position());
        assertEquals(1, note(s, 0, 2, 0).ledgerLines());
        assertEquals(12, note(s, 0, 3, 0).position());
        assertEquals(2, note(s, 0, 3, 0).ledgerLines());
        assertEquals(-3, note(s, 1, 0, 0).position());
        assertEquals(1, note(s, 1, 0, 0).ledgerLines());
        assertEquals(0, StaffLayout.ledgerLines(-1));
        assertEquals(0, StaffLayout.ledgerLines(9));
        // 低音谱表：C2 在下加二线
        assertEquals(-4, StaffLayout.position(SpelledPitch.spell(36, new KeySignature(0)), Clef.BASS));
        assertEquals(8, StaffLayout.position(SpelledPitch.spell(57, new KeySignature(0)), Clef.BASS)); // A3 顶线
    }

    @Test
    void midiConvention() {
        KeySignature c = new KeySignature(0);
        // MIDI 60 = C4：高音谱表下加一线（位置 -2）
        StaffLayout.Score t = score(0, new int[]{60, 0, 4}, new int[]{64, 4, 4}, new int[]{67, 8, 4});
        assertEquals(Clef.TREBLE, t.staves().get(0).clef());
        assertEquals("C4", note(t, 0, 0, 0).spelling().name());
        assertEquals(-2, note(t, 0, 0, 0).position());
        assertEquals(1, note(t, 0, 0, 0).ledgerLines());
        assertEquals(0, note(t, 0, 1, 0).position()); // E4 = 最下线
        assertEquals(0, note(t, 0, 1, 0).ledgerLines());
        assertEquals(2, note(t, 0, 2, 0).position()); // G4 = 第二线
        // 低音谱表：A3(57) = 顶线，G2(43) = 最下线，C4(60) = 上加一线
        assertEquals(8, StaffLayout.position(SpelledPitch.spell(57, c), Clef.BASS));
        assertEquals(0, StaffLayout.position(SpelledPitch.spell(43, c), Clef.BASS));
        assertEquals(10, StaffLayout.position(SpelledPitch.spell(60, c), Clef.BASS));
        StaffLayout.Score b = score(0, new int[]{57, 0, 4}, new int[]{43, 4, 4});
        assertEquals(Clef.BASS, b.staves().get(0).clef());
        assertEquals(8, note(b, 0, 0, 0).position());
        assertEquals(0, note(b, 0, 1, 0).position());
        // 中位数 < 60 → 低音谱号；= 60 → 高音谱号
        assertEquals(StaffMode.BASS, StaffLayout.chooseMode(sheet(new int[]{59, 0, 1}).notes()));
        assertEquals(StaffMode.TREBLE, StaffLayout.chooseMode(sheet(new int[]{60, 0, 1}).notes()));
        // 边界拼写：B#3 = MIDI 60，Cb4 = MIDI 59
        assertEquals("B#3", SpelledPitch.spell(60, new KeySignature(7)).name());
        assertEquals("Cb4", SpelledPitch.spell(59, new KeySignature(-7)).name());
    }

    @Test
    void stemDirections() {
        StaffLayout.Score s = score(0, new int[]{71, 0, 4}, new int[]{69, 4, 4}, new int[]{64, 8, 4},
                new int[]{64, 12, 4}, new int[]{79, 12, 4}, new int[]{72, 16, 16});
        List<StaffLayout.StaffEvent> ev = s.staves().get(0).measures().get(0).events();
        assertEquals(Stem.DOWN, ev.get(0).stem()); // B4 在中线
        assertEquals(Stem.UP, ev.get(1).stem());   // A4
        assertEquals(Stem.UP, ev.get(2).stem());   // E4
        assertEquals(Stem.DOWN, ev.get(3).stem()); // 和弦 E4+G5：G5 离中线更远
        assertEquals(Stem.NONE, s.staves().get(0).measures().get(1).events().get(0).stem()); // 全音符
        assertEquals(Stem.DOWN, StaffLayout.stemFor(2, 6)); // 等距朝下
    }

    @Test
    void beamGroupSharesStem() {
        // E4 E4 | G5 G5 同一拍内连梁：G5 最远 → 全组朝下
        StaffLayout.Score s = score(0, new int[]{64, 0, 1}, new int[]{64, 1, 1}, new int[]{79, 2, 1}, new int[]{79, 3, 1},
                new int[]{64, 4, 2}, new int[]{65, 6, 2});
        List<StaffLayout.StaffEvent> ev = s.staves().get(0).measures().get(0).events();
        for (int i = 0; i < 4; i++) assertEquals(Stem.DOWN, ev.get(i).stem());
        assertEquals(Stem.UP, ev.get(4).stem());
        assertEquals(Stem.UP, ev.get(5).stem());
        assertEquals(ev.get(4).beamGroup(), ev.get(5).beamGroup());
    }

    @Test
    void restsAndWholeBarRest() {
        StaffLayout.Score s = score(0, new int[]{72, 16, 4});
        StaffLayout.StaffEvent r = s.staves().get(0).measures().get(0).events().get(0);
        assertTrue(r.rest() && r.wholeBarRest());
        assertEquals(Duration.WHOLE, r.duration());
        assertEquals(Stem.NONE, r.stem());
        StaffLayout.StaffEvent q = s.staves().get(0).measures().get(1).events().get(1);
        assertTrue(q.rest());
        assertEquals(Duration.QUARTER, q.duration());
        assertEquals(4, s.timeSignature().numerator());
        assertEquals(4, s.timeSignature().denominator());
    }

    // ---- 谱号 ----

    @Test
    void clefChoice() {
        assertEquals(StaffMode.TREBLE, StaffLayout.chooseMode(sheet(new int[]{67, 0, 1}, new int[]{84, 1, 1}).notes()));
        assertEquals(StaffMode.BASS, StaffLayout.chooseMode(sheet(new int[]{42, 0, 1}, new int[]{57, 1, 1}).notes()));
        assertEquals(StaffMode.TREBLE, StaffLayout.chooseMode(sheet(new int[]{60, 0, 1}).notes()));
        assertEquals(StaffMode.TREBLE, StaffLayout.chooseMode(sheet(new int[]{62, 0, 1}, new int[]{92, 1, 1}).notes()));
        assertEquals(StaffMode.GRAND, StaffLayout.chooseMode(sheet(new int[]{42, 0, 1}, new int[]{82, 1, 1}).notes()));
        assertEquals(Clef.BASS, score(0, new int[]{48, 0, 4}).staves().get(0).clef());
    }

    @Test
    void grandStaffSplitsChords() {
        StaffLayout.Score s = score(0, new int[]{48, 0, 16}, new int[]{76, 0, 4}, new int[]{79, 4, 4}, new int[]{84, 8, 24});
        assertEquals(StaffMode.GRAND, s.mode());
        assertEquals(2, s.staves().size());
        StaffLayout.Staff treble = s.staves().get(0), bass = s.staves().get(1);
        assertEquals(Clef.TREBLE, treble.clef());
        assertEquals(Clef.BASS, bass.clef());
        assertEquals(treble.measures().size(), bass.measures().size());
        assertEquals(2, bass.measures().size());
        assertEquals(76, treble.measures().get(0).events().get(0).notes().get(0).pitch());
        assertEquals(48, bass.measures().get(0).events().get(0).notes().get(0).pitch());
        assertEquals(List.of(0), bass.measures().get(0).events().get(0).sourceIndices());
        assertTrue(bass.measures().get(1).events().get(0).wholeBarRest());
        // 低音谱表 C3(36) 位置：第二间
        assertEquals(3, bass.measures().get(0).events().get(0).notes().get(0).position());
    }
}
