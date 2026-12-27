package io.github.ch3225.fifteenkey.core.notate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 记谱测试的公共工具：构造乐谱、铺满检查。 */
final class NotateTesting {
    static final int Q = Score.PPQ;
    static final int E = Q / 2;
    static final int S = Q / 4;
    static final int BAR = 4 * Q;

    private NotateTesting() {
    }

    static Score score(TimeSigMap ts, KeySigMap ks, Part... parts) {
        return new Score(new ScoreMeta("t", "a", 1), TempoMap.constant(12000), ts, ks, List.of(parts));
    }

    static Score score(Part... parts) {
        return score(TimeSigMap.COMMON, KeySigMap.C_MAJOR, parts);
    }

    static TimeSigMap meter(int num, int den) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den)));
    }

    static KeySigMap key(int fifths) {
        return new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
    }

    static Part treble(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    static ChordEvent note(int tick, int dur, int... midis) {
        return ChordEvent.of(tick, dur, 80, midis);
    }

    static ChordEvent tiedNote(int tick, int dur, int midi) {
        return new ChordEvent(tick, dur, List.of(new NotePitch(midi, null, true, null)), 80, null, null);
    }

    /** 一行谱表上第 voiceOrder 条旋律线跨所有小节的元素。 */
    static List<Element> elements(NotatedPart np, int staff, int voiceOrder) {
        List<Element> out = new ArrayList<>();
        for (NotatedMeasure m : np.measures()) out.addAll(m.staves().get(staff).voices().get(voiceOrder).elements());
        return out;
    }

    static List<Element> notes(NotatedPart np) {
        List<Element> out = new ArrayList<>();
        for (Element e : elements(np, 0, 0)) if (!e.isRest()) out.add(e);
        return out;
    }

    static List<Integer> beams(List<Element> els) {
        List<Integer> out = new ArrayList<>();
        for (Element e : els) out.add(e.beamGroup());
        return out;
    }

    /** 片段首尾相接铺满 [start, end)，且都 &gt; 0。 */
    static void assertPiecesTile(List<Durations.Piece> ps, int start, int end) {
        assertFalse(ps.isEmpty());
        int t = start;
        for (Durations.Piece p : ps) {
            assertEquals(t, p.tick(), () -> "gap/overlap in " + describe(ps));
            assertTrue(p.duration() > 0);
            assertNotNull(p.value());
            t = p.endTick();
        }
        assertEquals(end, t);
    }

    /** 不变量：小节连续；谱表数正确；每条旋律线的元素铺满小节；各事件的片段按 pieceIndex 铺满事件（截断前提：数据合法）。 */
    static void assertTiles(Score score, NotatedPart np) {
        Part part = score.parts().get(np.partIndex());
        int expectStart = 0;
        for (NotatedMeasure m : np.measures()) {
            assertEquals(expectStart, m.startTick(), "measure " + m.index() + " start");
            assertEquals(score.timeSigs().measureStartTick(m.index()), m.startTick());
            assertEquals(part.staffType().staffCount(), m.staves().size());
            for (NotatedStaff st : m.staves()) {
                assertFalse(st.voices().isEmpty());
                for (NotatedVoice v : st.voices()) {
                    int t = m.startTick();
                    for (Element e : v.elements()) {
                        assertEquals(t, e.tick(), () -> "voice does not tile measure " + m.index() + ": " + v.elements());
                        assertTrue(e.duration() > 0);
                        assertNotNull(e.value());
                        if (e.isRest()) assertTrue(e.heads().isEmpty());
                        else assertFalse(e.heads().isEmpty());
                        t = e.endTick();
                    }
                    assertEquals(m.endTick(), t, "voice end in measure " + m.index());
                }
            }
            expectStart = m.endTick();
        }
        // 事件覆盖
        if (!score.validate().isEmpty()) return;
        for (int s = 0; s < part.staffType().staffCount(); s++) {
            int order = 0;
            for (int vi = 0; vi < part.voices().size(); vi++) {
                Voice v = part.voices().get(vi);
                if (v.staff() != s) continue;
                List<Element> els = elements(np, s, order);
                assertEquals(vi, np.measures().get(0).staves().get(s).voices().get(order).voiceIndex());
                for (int ei = 0; ei < v.events().size(); ei++) {
                    Event ev = v.events().get(ei);
                    List<Element> pieces = new ArrayList<>();
                    for (Element e : els) if (e.sourceEvent() == ei) pieces.add(e);
                    pieces.sort(Comparator.comparingInt(Element::pieceIndex));
                    assertFalse(pieces.isEmpty(), "event " + ei + " missing");
                    int t = ev.tick();
                    for (int k = 0; k < pieces.size(); k++) {
                        assertEquals(k, pieces.get(k).pieceIndex());
                        assertEquals(t, pieces.get(k).tick());
                        t = pieces.get(k).endTick();
                    }
                    assertEquals(ev.endTick(), t, "event " + ei + " end");
                }
                order++;
            }
        }
    }

    static String describe(List<Durations.Piece> ps) {
        StringBuilder sb = new StringBuilder();
        for (Durations.Piece p : ps) {
            sb.append(p.tick()).append('+').append(p.duration()).append('(').append(p.value().type());
            if (p.value().dots() > 0) sb.append('.');
            if (p.wholeBarRest()) sb.append('W');
            sb.append(") ");
        }
        return sb.toString().trim();
    }
}
