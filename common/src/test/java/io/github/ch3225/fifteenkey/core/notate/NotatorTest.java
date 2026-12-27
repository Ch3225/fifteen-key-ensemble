package io.github.ch3225.fifteenkey.core.notate;

import static io.github.ch3225.fifteenkey.core.notate.NotateTesting.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.ConversionResult;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter.LegacySheet;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class NotatorTest {
    private static NotatedPart notate(Score s) {
        assertEquals(List.of(), s.validate());
        NotatedPart np = Notator.notate(s, 0, 1);
        assertTiles(s, np);
        return np;
    }

    private static Event[] run(int start, int len, int count, int midi) {
        Event[] out = new Event[count];
        for (int i = 0; i < count; i++) out[i] = note(start + i * len, len, midi);
        return out;
    }

    private static List<Accidental> shown(List<Element> notes) {
        List<Accidental> out = new ArrayList<>();
        for (Element e : notes) for (Head h : e.heads()) out.add(h.shown());
        return out;
    }

    // ---------- 小节、休止 ----------

    @Test
    void emptyPartIsOneWholeBarRest() {
        Score s = score(new Part("e", 0, StaffType.SINGLE_TREBLE, List.of()));
        NotatedPart np = notate(s);
        assertEquals(1, np.measures().size());
        NotatedMeasure m = np.measures().get(0);
        assertTrue(m.showTimeSig());
        assertTrue(m.showKeySig());
        NotatedVoice v = m.staves().get(0).voices().get(0);
        assertEquals(-1, v.voiceIndex());
        assertEquals(1, v.elements().size());
        Element r = v.elements().get(0);
        assertTrue(r.isRest());
        assertTrue(r.wholeBarRest());
        assertEquals(BAR, r.duration());
        assertEquals(-1, r.sourceEvent());
    }

    @Test
    void measureCountCoversAllPartsAndMinMeasures() {
        Score s = score(new Part("e", 0, StaffType.SINGLE_TREBLE, List.of()), treble(note(2 * BAR + Q, Q, 60)));
        NotatedPart p0 = Notator.notate(s, 0, 1);
        assertEquals(3, p0.measures().size());
        assertTiles(s, p0);
        assertEquals(5, Notator.notate(s, 0, 5).measures().size());
        NotatedPart p1 = Notator.notate(s, 1, 0);
        assertEquals(3, p1.measures().size());
        assertTiles(s, p1);
        assertTrue(elements(p1, 0, 0).get(0).wholeBarRest());
        assertThrows(IllegalArgumentException.class, () -> Notator.notate(s, 2, 1));
    }

    @Test
    void restsFillGapsAndPartialBars() {
        NotatedPart np = notate(score(treble(note(Q, Q, 67), note(BAR + 3 * Q, Q, 67))));
        List<Element> m0 = np.measures().get(0).staves().get(0).voices().get(0).elements();
        assertEquals(List.of(true, false, true), List.of(m0.get(0).isRest(), m0.get(1).isRest(), m0.get(2).isRest()));
        assertEquals(2 * Q, m0.get(2).duration()); // 后半小节 = 二分休止
        assertFalse(m0.get(2).wholeBarRest());
        List<Element> m1 = np.measures().get(1).staves().get(0).voices().get(0).elements();
        assertEquals(3, m1.size()); // 二分休止 + 四分休止 + 音
        assertEquals(new NotatedValue(NotatedValue.HALF, 0), m1.get(0).value());
        assertEquals(new NotatedValue(NotatedValue.QUARTER, 0), m1.get(1).value());
    }

    @Test
    void explicitRestEventKeepsSourceIndex() {
        NotatedPart np = notate(score(treble(note(0, Q, 60), RestEvent.of(Q, Q))));
        Element r = elements(np, 0, 0).get(1);
        assertTrue(r.isRest());
        assertEquals(1, r.sourceEvent());
    }

    @Test
    void signatureFlagsFollowChanges() {
        TimeSigMap ts = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(2, 3, 4)));
        KeySigMap ks = new KeySigMap(List.of(new KeySigMap.Change(BAR, 2)));
        Score s = score(ts, ks, treble(note(2 * BAR + 1440, Q, 60)));
        NotatedPart np = notate(s);
        assertEquals(4, np.measures().size());
        List<Boolean> tsFlags = new ArrayList<>(), ksFlags = new ArrayList<>();
        List<Integer> fifths = new ArrayList<>();
        for (NotatedMeasure m : np.measures()) {
            tsFlags.add(m.showTimeSig());
            ksFlags.add(m.showKeySig());
            fifths.add(m.fifths());
        }
        assertEquals(List.of(true, false, true, false), tsFlags);
        assertEquals(List.of(true, true, false, false), ksFlags);
        assertEquals(List.of(0, 2, 2, 2), fifths);
        assertEquals(1440, np.measures().get(3).lengthTicks());
        assertEquals(3, np.measures().get(3).num());
    }

    // ---------- 拆分与延音 ----------

    @Test
    void noteAcrossBarlineIsSplitAndTied() {
        NotatedPart np = notate(score(treble(note(3 * Q, 2 * Q, 67))));
        List<Element> ns = notes(np);
        assertEquals(2, ns.size());
        assertEquals(0, ns.get(0).pieceIndex());
        assertEquals(1, ns.get(1).pieceIndex());
        assertTrue(ns.get(0).heads().get(0).tieToNext());
        assertFalse(ns.get(0).heads().get(0).tieFromPrev());
        assertTrue(ns.get(1).heads().get(0).tieFromPrev());
        assertFalse(ns.get(1).heads().get(0).tieToNext());
    }

    @Test
    void fiveBarNote() {
        NotatedPart np = notate(score(treble(note(0, 5 * BAR, 60, 64))));
        List<Element> ns = notes(np);
        assertEquals(5, ns.size());
        for (int i = 0; i < 5; i++) {
            assertEquals(new NotatedValue(NotatedValue.WHOLE, 0), ns.get(i).value());
            assertEquals(2, ns.get(i).heads().size());
            assertEquals(i > 0, ns.get(i).heads().get(1).tieFromPrev());
            assertEquals(i < 4, ns.get(i).heads().get(1).tieToNext());
        }
    }

    @Test
    void tiesFromData() {
        NotatedPart np = notate(score(treble(tiedNote(0, Q, 60), note(Q, Q, 60, 64))));
        List<Element> ns = notes(np);
        assertTrue(ns.get(0).heads().get(0).tieToNext());
        Head c = ns.get(1).heads().get(0), e = ns.get(1).heads().get(1);
        assertTrue(c.tieFromPrev());
        assertFalse(e.tieFromPrev());
    }

    @Test
    void storedNotatedValueIsRespected() {
        Event half = new ChordEvent(Q, 2 * Q, List.of(NotePitch.of(67)), 80, null,
                new NotatedValue(NotatedValue.HALF, 0));
        NotatedPart np = notate(score(treble(half)));
        List<Element> ns = notes(np);
        assertEquals(1, ns.size()); // 跨第 3 拍也不拆
        assertEquals(new NotatedValue(NotatedValue.HALF, 0), ns.get(0).value());
        // 不带提示时按规则拆开
        assertEquals(2, notes(notate(score(treble(note(Q, 2 * Q, 67))))).size());
    }

    @Test
    void tupletEventsKeptIntact() {
        Tuplet t = new Tuplet(3, 2, 0);
        NotatedValue eighth = new NotatedValue(NotatedValue.EIGHTH, 0);
        Score s = score(treble(
                new ChordEvent(0, 160, List.of(NotePitch.of(60)), 80, t, eighth),
                new ChordEvent(160, 160, List.of(NotePitch.of(62)), 80, t, eighth),
                new ChordEvent(320, 160, List.of(NotePitch.of(64)), 80, t, null)));
        NotatedPart np = notate(s);
        List<Element> ns = notes(np);
        assertEquals(3, ns.size());
        for (Element e : ns) {
            assertEquals(160, e.duration());
            assertEquals(eighth, e.value());
            assertEquals(t, e.tuplet());
            assertEquals(0, e.beamGroup());
        }
    }

    @Test
    void overlappingEventsDoNotThrow() {
        Score s = score(treble(note(0, 2 * Q, 60), note(Q, Q, 62), note(Q, Q, 64)));
        assertFalse(s.validate().isEmpty());
        NotatedPart np = Notator.notate(s, 0, 1);
        assertTiles(s, np);
        List<Element> ns = notes(np);
        assertEquals(2, ns.size());
        assertEquals(Q, ns.get(0).duration()); // 前一个在后一个起点截断
        assertEquals(64, ns.get(1).heads().get(0).midi()); // 同起点的两个只留后一个
    }

    // ---------- 变音记号 ----------

    @Test
    void keySignatureAccidentals() {
        Score g = score(TimeSigMap.COMMON, key(1), treble(note(0, Q, 66), note(Q, Q, 65), note(2 * Q, Q, 66)));
        List<Element> ns = notes(notate(g));
        assertEquals(List.of(Accidental.NONE, Accidental.NATURAL, Accidental.SHARP), shown(ns));
        assertEquals(new Spelling(3, 1), ns.get(0).heads().get(0).spelling());
        Score f = score(TimeSigMap.COMMON, key(-1), treble(note(0, Q, 70), note(Q, Q, 71)));
        assertEquals(List.of(Accidental.NONE, Accidental.NATURAL), shown(notes(notate(f))));
    }

    @Test
    void repeatAndCancelInBar() {
        Score s = score(treble(note(0, Q, 66), note(Q, Q, 66), note(2 * Q, Q, 65), note(3 * Q, Q, 66),
                note(BAR, Q, 66)));
        assertEquals(List.of(Accidental.SHARP, Accidental.NONE, Accidental.NATURAL, Accidental.SHARP,
                Accidental.SHARP), shown(notes(notate(s))));
    }

    @Test
    void sameLetterOtherOctaveNeedsItsOwn() {
        Score s = score(treble(note(0, Q, 66), note(Q, Q, 78), note(2 * Q, Q, 66, 78)));
        assertEquals(List.of(Accidental.SHARP, Accidental.SHARP, Accidental.NONE, Accidental.NONE),
                shown(notes(notate(s))));
    }

    @Test
    void tieOverBarlineHidesAndDoesNotCarryAccidental() {
        Score s = score(treble(note(3 * Q, 2 * Q, 66), note(BAR + Q, Q, 66)));
        List<Element> ns = notes(notate(s));
        assertEquals(3, ns.size());
        assertEquals(List.of(Accidental.SHARP, Accidental.NONE, Accidental.SHARP), shown(ns));
        assertTrue(ns.get(1).heads().get(0).tieFromPrev());
    }

    @Test
    void storedSpellingIsUsed() {
        Event gflat = new ChordEvent(0, Q, List.of(new NotePitch(66, new Spelling(4, -1), false, null)), 80, null, null);
        List<Element> ns = notes(notate(score(treble(gflat))));
        Head h = ns.get(0).heads().get(0);
        assertEquals(new Spelling(4, -1), h.spelling());
        assertEquals(Accidental.FLAT, h.shown());
        assertEquals(2, h.staffPosition()); // G4 线
    }

    @Test
    void accidentalsShareStaffAcrossVoices() {
        Part p = new Part("two", 0, StaffType.SINGLE_TREBLE, List.of(
                new Voice(0, List.of(note(0, BAR, 78))),
                new Voice(0, List.of(note(0, Q, 66), note(Q, Q, 66), note(2 * Q, 2 * Q, 78)))));
        Score s = score(p);
        NotatedPart np = notate(s);
        List<Element> upper = elements(np, 0, 0), lower = elements(np, 0, 1);
        assertEquals(Accidental.SHARP, upper.get(0).heads().get(0).shown());
        assertEquals(Accidental.SHARP, lower.get(0).heads().get(0).shown());
        assertEquals(Accidental.NONE, lower.get(1).heads().get(0).shown());
        assertEquals(Accidental.NONE, lower.get(2).heads().get(0).shown());
        // 多旋律线：第一条朝上，其余朝下
        assertTrue(upper.get(0).stemUp());
        assertFalse(lower.get(0).stemUp());
    }

    // ---------- 符杠、符干 ----------

    @Test
    void eighthsInFourFourBeamInFours() {
        assertEquals(List.of(0, 0, 0, 0, 1, 1, 1, 1), beams(notes(notate(score(treble(run(0, E, 8, 67)))))));
    }

    @Test
    void eighthPairThenQuarters() {
        Score s = score(treble(note(0, E, 67), note(E, E, 67), note(Q, Q, 67), note(2 * Q, Q, 67), note(3 * Q, Q, 67)));
        assertEquals(List.of(0, 0, -1, -1, -1), beams(notes(notate(s))));
    }

    @Test
    void sixEightBeamsInThrees() {
        Score s = score(meter(6, 8), KeySigMap.C_MAJOR, treble(run(0, E, 6, 67)));
        assertEquals(List.of(0, 0, 0, 1, 1, 1), beams(notes(notate(s))));
    }

    @Test
    void threeFourEighthsBeamTogether() {
        Score s = score(meter(3, 4), KeySigMap.C_MAJOR, treble(run(0, E, 6, 67)));
        assertEquals(List.of(0, 0, 0, 0, 0, 0), beams(notes(notate(s))));
    }

    @Test
    void restBreaksBeam() {
        List<Event> evs = new ArrayList<>(List.of(run(0, E, 3, 67)));
        evs.addAll(List.of(run(2 * Q, E, 4, 67)));
        NotatedPart np = notate(score(treble(evs.toArray(new Event[0]))));
        List<Element> els = elements(np, 0, 0);
        assertTrue(els.get(3).isRest());
        assertEquals(List.of(0, 0, -1, -1, 1, 1, 1, 1), beams(els));
    }

    @Test
    void sixteenthsBeamPerBeat() {
        List<Integer> b = beams(notes(notate(score(treble(run(0, S, 16, 67))))));
        assertEquals(List.of(0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3), b);
    }

    @Test
    void stemDirections() {
        Score s = score(treble(note(0, Q, 71), note(Q, Q, 67), note(2 * Q, Q, 84), note(3 * Q, Q, 64, 67)));
        List<Element> ns = notes(notate(s));
        assertFalse(ns.get(0).stemUp()); // 中间线 B4：朝下
        assertTrue(ns.get(1).stemUp());
        assertFalse(ns.get(2).stemUp());
        assertTrue(ns.get(3).stemUp());
        // 符杠组统一：E4 与 A5 → 离中间线最远的是 A5（上方 6 格）→ 朝下
        List<Element> pair = notes(notate(score(treble(note(0, E, 64), note(E, E, 81)))));
        assertEquals(pair.get(0).beamGroup(), pair.get(1).beamGroup());
        assertFalse(pair.get(0).stemUp());
        assertFalse(pair.get(1).stemUp());
    }

    // ---------- 谱表 ----------

    @Test
    void grandStaffWithEmptyLowerStaff() {
        Part p = new Part("g", 0, StaffType.GRAND, List.of(new Voice(0, List.of(note(0, BAR + Q, 72)))));
        Score s = score(p);
        NotatedPart np = notate(s);
        assertEquals(2, np.measures().size());
        for (NotatedMeasure m : np.measures()) {
            assertEquals(Clef.TREBLE, m.staves().get(0).clef());
            NotatedStaff lower = m.staves().get(1);
            assertEquals(Clef.BASS, lower.clef());
            assertEquals(1, lower.voices().size());
            assertEquals(-1, lower.voices().get(0).voiceIndex());
            assertTrue(lower.voices().get(0).elements().get(0).wholeBarRest());
        }
    }

    @Test
    void bassStaffPositions() {
        Part p = new Part("b", 0, StaffType.SINGLE_BASS, List.of(new Voice(0, List.of(note(0, Q, 43), note(Q, Q, 57)))));
        NotatedPart np = notate(score(p));
        assertEquals(Clef.BASS, np.measures().get(0).staves().get(0).clef());
        List<Element> ns = notes(np);
        assertEquals(0, ns.get(0).heads().get(0).staffPosition());
        assertEquals(8, ns.get(1).heads().get(0).staffPosition());
    }

    // ---------- 转换来的乐谱 ----------

    private static LegacySheet randomSheet(long seed, int count, int lo, int hi) {
        Random r = new Random(seed);
        List<SheetNote> ns = new ArrayList<>();
        int t = 0;
        for (int i = 0; i < count; i++) {
            t += r.nextInt(4);
            int len = 1 + r.nextInt(9);
            ns.add(new SheetNote(lo + r.nextInt(hi - lo) - LegacyConverter.MM_TO_MIDI_OFFSET, t, len, 64));
            if (r.nextInt(3) == 0) {
                ns.add(new SheetNote(lo + r.nextInt(hi - lo) - LegacyConverter.MM_TO_MIDI_OFFSET, t, len, 64));
            }
        }
        return new LegacySheet(new SheetData(ns, 8, 12), 0, "r" + seed);
    }

    @Test
    void legacyConvertedScoresNotate() {
        List<ConversionResult> results = List.of(
                LegacyConverter.convert(List.of(randomSheet(1, 80, 55, 80))),
                LegacyConverter.convert(List.of(randomSheet(2, 80, 30, 95), randomSheet(3, 50, 40, 70))),
                LegacyConverter.convert(List.of(randomSheet(4, 60, 50, 85)), 3), // 三连音网格：长度不在六十四分网格上
                LegacyConverter.convert(List.of(randomSheet(5, 60, 50, 85)), 6));
        for (ConversionResult r : results) {
            Score s = r.score();
            assertEquals(List.of(), s.validate());
            for (int pi = 0; pi < s.parts().size(); pi++) {
                NotatedPart np = Notator.notate(s, pi, 1);
                assertTiles(s, np);
            }
        }
    }
}
