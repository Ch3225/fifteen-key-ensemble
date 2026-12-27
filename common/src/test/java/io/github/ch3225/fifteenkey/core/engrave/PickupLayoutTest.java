package io.github.ch3225.fifteenkey.core.engrave;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 排版层的 tick ↔ x / 小节换算在有弱起小节时仍然正确；小节号不印弱起。 */
class PickupLayoutTest {
    private static final int Q = 480;
    private static final int BAR = 4 * Q;

    private static PageLayout layout(int pickup, int bars) {
        List<Event> ev = new ArrayList<>();
        if (pickup > 0) ev.add(ChordEvent.of(0, pickup, 90, 64));
        for (int i = 0; i < bars; i++) ev.add(ChordEvent.of(pickup + i * BAR, BAR, 90, 60));
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, ev)));
        TimeSigMap ts = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4)), pickup);
        Score s = new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), ts, KeySigMap.C_MAJOR, List.of(p));
        assertEquals(List.of(), s.validate());
        return Engraver.layout(Notator.notate(s, 0, 0), LayoutParams.defaults(420f));
    }

    @Test
    void measureLookupFollowsThePickup() {
        PageLayout l = layout(Q, 3);
        assertEquals(4, l.measureCount());
        assertEquals(0, l.measureAtTick(0));
        assertEquals(0, l.measureAtTick(Q - 1));
        assertEquals(1, l.measureAtTick(Q));
        assertEquals(1, l.measureAtTick(Q + BAR - 1));
        assertEquals(2, l.measureAtTick(Q + BAR));
        // x 随 tick 单调，弱起小节比整小节窄
        float x0 = l.xOfTick(0), x1 = l.xOfTick(Q), x2 = l.xOfTick(Q + BAR);
        assertTrue(x0 < x1 && x1 < x2);
        assertEquals(l.systemOfMeasure(0), l.systemOfMeasure(2));
        assertTrue(x1 - x0 < x2 - x1, "pickup bar is narrower than a full bar");
    }

    @Test
    void tickAtAndSnapStayInsideThePickupBar() {
        PageLayout l = layout(Q, 3);
        // 弱起小节里：每个 x 取到 [0, 479]，吸附到 240 的整数倍（弱起 1 拍 = 整小节第 4 拍，240 网格对齐）
        float xa = l.xOfTick(0), xb = l.xOfTick(Q);
        for (float x = xa - 5; x < xb + 5; x += 3f) {
            int t = l.tickAt(0, x);
            assertTrue(t >= 0 && t < Q, "tickAt " + t);
            int snapped = l.snapTick(0, x, Q / 2);
            assertTrue(snapped == 0 || snapped == Q / 2, "snap " + snapped);
        }
        assertEquals(0, l.snapTick(0, xa - 100, Q / 2));
        assertEquals(Q / 2, l.snapTick(0, xb - 0.01f, Q / 2));
        // 整小节里仍从小节起点算
        assertEquals(Q + Q, l.snapTick(1, l.xOfTick(2 * Q) + 0.2f, Q));
    }

    @Test
    void snapGridIsAlignedToTheBeatsOfTheFullBar() {
        // 弱起半拍（八分）：整小节第 4 拍后半；按拍（480）吸附时弱起里只有起点这一个候选
        PageLayout l = layout(Q / 2, 2);
        for (float x = l.xOfTick(0) - 3; x < l.xOfTick(Q / 2) + 3; x += 2f) {
            assertEquals(0, l.snapTick(0, x, Q));
        }
        // 按 120 吸附：0 与 120 都在网格上（弱起 240 = 整小节里 1680 起，1680 是 120 的整数倍）
        PageLayout fine = layout(Q / 2, 2);
        boolean saw120 = false;
        for (float x = fine.xOfTick(0); x < fine.xOfTick(Q / 2); x += 0.5f) {
            int t = fine.snapTick(0, x, 120);
            assertTrue(t % 120 == 0 && t < Q / 2);
            saw120 |= t == 120;
        }
        assertTrue(saw120);
    }

    @Test
    void firstBarIsTheSameAsBeforeWithoutPickup() {
        PageLayout l = layout(0, 3);
        assertEquals(3, l.measureCount());
        assertEquals(0, l.measureAtTick(BAR - 1));
        assertEquals(1, l.measureAtTick(BAR));
        assertEquals(BAR, l.snapTick(1, l.xOfTick(BAR) - 0.1f, Q));
    }
}
