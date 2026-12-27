package io.github.ch3225.fifteenkey.core.notate;

import static io.github.ch3225.fifteenkey.core.notate.NotateTesting.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 弱起小节的记谱：短的第一小节、不重复拍号、小节号、靠右对齐的拍子强弱。 */
class PickupNotateTest {
    private static TimeSigMap ts(int num, int den, int pickup) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den)), pickup);
    }

    @Test
    void oneBeatPickupInFourFour() {
        Score s = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble(
                note(0, Q, 64),
                note(Q, Q, 60), note(2 * Q, Q, 62), note(3 * Q, Q, 64), note(4 * Q, Q, 65)));
        assertEquals(List.of(), s.validate());
        NotatedPart np = Notator.notate(s, 0, 0);
        assertTiles(s, np);
        assertEquals(2, np.measures().size());
        NotatedMeasure pick = np.measures().get(0);
        assertTrue(pick.pickup());
        assertEquals(0, pick.number());
        assertEquals(0, pick.startTick());
        assertEquals(Q, pick.lengthTicks());
        assertEquals(Q - BAR, pick.metricStartTick());
        assertEquals(4, pick.num());
        assertEquals(4, pick.den());
        assertTrue(pick.showTimeSig(), "the first bar of the score shows the meter");
        NotatedMeasure full = np.measures().get(1);
        assertFalse(full.pickup());
        assertEquals(1, full.number());
        assertEquals(Q, full.startTick());
        assertEquals(BAR, full.lengthTicks());
        assertEquals(full.startTick(), full.metricStartTick());
        assertFalse(full.showTimeSig(), "no second time signature after the pickup");
        // 弱起里是一个四分音符，不是休止
        List<Element> pe = pick.staves().get(0).voices().get(0).elements();
        assertEquals(1, pe.size());
        assertFalse(pe.get(0).isRest());
        assertEquals(NotatedValue.QUARTER, pe.get(0).value().type());
    }

    @Test
    void oneBeatPickupInThreeFour() {
        Score s = score(ts(3, 4, Q), KeySigMap.C_MAJOR, treble(
                note(0, Q, 67),
                note(Q, 3 * Q, 72), note(4 * Q, Q, 71)));
        NotatedPart np = Notator.notate(s, 0, 0);
        assertTiles(s, np);
        assertEquals(3, np.measures().size());
        assertEquals(Q, np.measures().get(0).lengthTicks());
        assertEquals(3 * Q, np.measures().get(1).lengthTicks());
        assertEquals(List.of(0, 1, 2), List.of(0, np.measures().get(1).number(), np.measures().get(2).number()));
        assertEquals(3, np.measures().get(0).num());
        assertEquals(Q - 3 * Q, np.measures().get(0).metricStartTick());
        assertEquals(List.of(true, false, false), List.of(np.measures().get(0).showTimeSig(),
                np.measures().get(1).showTimeSig(), np.measures().get(2).showTimeSig()));
    }

    @Test
    void emptyPickupIsARealRestNotAWholeBarRest() {
        Score s = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble(note(Q, BAR, 60)));
        NotatedPart np = Notator.notate(s, 0, 0);
        assertTiles(s, np);
        List<Element> pe = np.measures().get(0).staves().get(0).voices().get(0).elements();
        assertEquals(1, pe.size());
        assertTrue(pe.get(0).isRest());
        assertFalse(pe.get(0).wholeBarRest());
        assertEquals(NotatedValue.QUARTER, pe.get(0).value().type());
        // 空谱 + 弱起：弱起 + 一个整小节（整小节是整小节休止）
        Score empty = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble());
        NotatedPart ne = Notator.notate(empty, 0, 0);
        assertEquals(2, ne.measures().size());
        assertTrue(ne.measures().get(1).staves().get(0).voices().get(0).elements().get(0).wholeBarRest());
    }

    @Test
    void pickupBeamingAndSplittingAreAlignedToTheRightOfTheBar() {
        // 4/4，弱起 3 个八分音符（占第 3 拍后半 + 第 4 拍）：第 3 拍后半单独，第 4 拍两个八分连杠
        Score s = score(ts(4, 4, 3 * E), KeySigMap.C_MAJOR, treble(
                note(0, E, 60), note(E, E, 62), note(2 * E, E, 64),
                note(3 * E, BAR, 65)));
        NotatedPart np = Notator.notate(s, 0, 0);
        assertTiles(s, np);
        List<Element> pe = np.measures().get(0).staves().get(0).voices().get(0).elements();
        assertEquals(3, pe.size());
        assertEquals(-1, pe.get(0).beamGroup());
        assertTrue(pe.get(1).beamGroup() >= 0);
        assertEquals(pe.get(1).beamGroup(), pe.get(2).beamGroup());
        // 弱起两个八分（一拍）：整拍内连杠
        Score two = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble(note(0, E, 60), note(E, E, 62), note(Q, BAR, 65)));
        List<Element> te = Notator.notate(two, 0, 0).measures().get(0).staves().get(0).voices().get(0).elements();
        assertEquals(te.get(0).beamGroup(), te.get(1).beamGroup());
        assertTrue(te.get(0).beamGroup() >= 0);
    }

    @Test
    void durationSplittingUsesTheRightAlignedBeatGrid() {
        // 弱起 1 拍 = 整小节第 4 拍；一个全长的音拆分：弱起内一个四分
        List<Durations.Piece> in = Durations.splitNote(0, Q, ts(4, 4, Q));
        assertPiecesTile(in, 0, Q);
        assertEquals(1, in.size());
        assertEquals(NotatedValue.QUARTER, in.get(0).value().type());
        // 跨过弱起/整小节分界的音：在分界处断开（二分音符 = 弱起四分 + 整小节里的四分）
        List<Durations.Piece> cross = Durations.splitNote(0, 2 * Q, ts(4, 4, Q));
        assertPiecesTile(cross, 0, 2 * Q);
        assertEquals(2, cross.size());
        assertEquals(Q, cross.get(0).endTick());
        // 弱起 2 拍（4/4）里的 2 拍音：从第 3 拍开始的二分音符 = 允许（右对齐后在半小节处）
        List<Durations.Piece> half = Durations.splitNote(0, 2 * Q, ts(4, 4, 2 * Q));
        assertEquals(1, half.size());
        assertEquals(NotatedValue.HALF, half.get(0).value().type());
        // 弱起的空白：拍子上的休止不跨拍
        List<Durations.Piece> rests = Durations.splitRest(0, 3 * E, ts(4, 4, 3 * E));
        assertPiecesTile(rests, 0, 3 * E);
        assertTrue(rests.size() >= 2, "3 eighths rest starting on an off-beat is split at the beat: " + describe(rests));
    }

    @Test
    void noteAcrossThePickupBarlineIsTied() {
        Score s = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble(note(0, 2 * Q, 60)));
        NotatedPart np = Notator.notate(s, 0, 0);
        assertTiles(s, np);
        List<Element> pe = np.measures().get(0).staves().get(0).voices().get(0).elements();
        assertEquals(1, pe.size());
        assertTrue(pe.get(0).heads().get(0).tieToNext());
        Element next = np.measures().get(1).staves().get(0).voices().get(0).elements().get(0);
        assertTrue(next.heads().get(0).tieFromPrev());
        assertEquals(Q, next.tick());
    }

    @Test
    void measureCountCoversTheEndAndAtLeastPickupPlusOne() {
        Score s = score(ts(4, 4, Q), KeySigMap.C_MAJOR, treble(note(0, Q, 60), note(Q, BAR, 62), note(Q + BAR, Q, 64)));
        assertEquals(3, Notator.notate(s, 0, 0).measures().size());
        assertEquals(6, Notator.notate(s, 0, 6).measures().size());
        // 没有弱起的行为不变
        Score plain = score(treble(note(0, BAR, 60), note(BAR, Q, 62)));
        NotatedPart pn = Notator.notate(plain, 0, 0);
        assertEquals(2, pn.measures().size());
        assertEquals(1, pn.measures().get(0).number());
        assertEquals(2, pn.measures().get(1).number());
        assertFalse(pn.measures().get(0).pickup());
    }
}
