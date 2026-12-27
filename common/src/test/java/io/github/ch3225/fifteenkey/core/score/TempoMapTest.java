package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class TempoMapTest {
    private static final double EPS = 1e-9;

    /** 恒速、加速、跳变、减速、等速“渐变”都有的速度表。 */
    private static TempoMap complex() {
        return TempoMap.builder()
                .point(0, 9000)
                .ramp(960, 4800, 9000, 15000)
                .point(6000, 10000)
                .ramp(6500, 8420, 20000, 4000)
                .ramp(8420, 9000, 7777, 7777)
                .build();
    }

    /** 以 1/16 tick 为步长的中点积分；格点对齐整数 tick，速度跳变不会落在格内。ticks 须升序且 ≥ 0。 */
    private static double[] numericSeconds(TempoMap t, int[] ticks) {
        final double h = 1.0 / 16;
        double[] out = new double[ticks.length];
        double acc = 0;
        int idx = 0;
        for (long cell = 0; idx < ticks.length; cell++) {
            double a = cell * h;
            while (idx < ticks.length && ticks[idx] <= a) out[idx++] = acc;
            if (idx >= ticks.length) break;
            acc += h * 60.0 / (Score.PPQ * t.bpmAt(a + h / 2));
        }
        return out;
    }

    @Test
    void constantTempo() {
        TempoMap t = TempoMap.constant(12000);
        assertEquals(120.0, t.bpmAt(0), EPS);
        assertEquals(0.5, t.secondsAt(480), EPS);
        assertEquals(2.0, t.secondsAt(1920), EPS);
        assertEquals(1920.0, t.tickAtSeconds(2.0), EPS);
        assertTrue(t.isConstant());
        assertEquals(12000, t.initialBpm100());
    }

    @Test
    void emptyMapIs120Bpm() {
        TempoMap t = new TempoMap(List.of(), List.of());
        assertEquals(120.0, t.bpmAt(12345), EPS);
        assertEquals(1.0, t.secondsAt(960), EPS);
        assertEquals(TempoMap.DEFAULT_BPM100, t.initialBpm100());
    }

    @Test
    void stepChanges() {
        TempoMap t = TempoMap.builder().point(0, 12000).point(960, 6000).point(1920, 24000).build();
        assertEquals(1.0, t.secondsAt(960), EPS);
        assertEquals(3.0, t.secondsAt(1920), EPS);
        assertEquals(3.25, t.secondsAt(2400), EPS);
        assertEquals(60.0, t.bpmAt(1919), EPS);
        assertEquals(240.0, t.bpmAt(1920), EPS);
        assertEquals(1200.0, t.tickAtSeconds(1.5), EPS);
        assertEquals(2400.0, t.tickAtSeconds(3.25), EPS);
        assertFalse(t.isConstant());
    }

    @Test
    void tempoBeforeFirstChangeUsesItsStartTempo() {
        TempoMap t = TempoMap.builder().point(480, 6000).build();
        assertEquals(60.0, t.bpmAt(0), EPS);
        assertEquals(2.0, t.secondsAt(960), EPS);
        TempoMap r = TempoMap.builder().ramp(480, 960, 6000, 12000).build();
        assertEquals(60.0, r.bpmAt(100), EPS);
        assertEquals(1.0, r.secondsAt(480), EPS);
        assertEquals(6000, r.initialBpm100());
    }

    @Test
    void rampClosedForm() {
        // 60 → 120 bpm 用 480 tick：k = 0.125 bpm/tick，s = 60/(480·0.125)·ln 2 = ln 2
        TempoMap t = TempoMap.builder().ramp(0, 480, 6000, 12000).build();
        assertEquals(Math.log(2), t.secondsAt(480), 1e-12);
        assertEquals(90.0, t.bpmAt(240), EPS);
        assertEquals(120.0, t.bpmAt(480), EPS);
        assertEquals(120.0, t.bpmAt(10000), EPS);
        assertEquals(Math.log(2) + 0.5, t.secondsAt(960), 1e-12);
        assertEquals(480.0, t.tickAtSeconds(Math.log(2)), 1e-9);
    }

    @Test
    void bpmAtFollowsSegments() {
        TempoMap t = complex();
        assertEquals(90.0, t.bpmAt(0), EPS);
        assertEquals(90.0, t.bpmAt(960), EPS);
        assertEquals(120.0, t.bpmAt(2880), EPS);
        assertEquals(150.0, t.bpmAt(4800), EPS);
        assertEquals(150.0, t.bpmAt(5999), EPS);
        assertEquals(100.0, t.bpmAt(6000), EPS);
        assertEquals(200.0, t.bpmAt(6500), EPS);
        assertEquals(120.0, t.bpmAt(7460), EPS);
        assertEquals(77.77, t.bpmAt(8420), EPS);
        assertEquals(77.77, t.bpmAt(20000), EPS);
        assertEquals(9000, t.initialBpm100());
    }

    @Test
    void rampsMatchNumericIntegration() {
        TempoMap t = complex();
        int[] ticks = new int[80];
        for (int i = 0; i < ticks.length; i++) ticks[i] = i * 137;
        double[] num = numericSeconds(t, ticks);
        for (int i = 0; i < ticks.length; i++) {
            assertEquals(num[i], t.secondsAt(ticks[i]), 1e-7, "tick " + ticks[i]);
        }
    }

    @Test
    void nearlyFlatRampIsStable() {
        TempoMap t = TempoMap.builder().ramp(0, 1920, 12000, 12001).build();
        double expected = numericSeconds(t, new int[]{1920})[0];
        assertEquals(expected, t.secondsAt(1920), 1e-10);
        assertEquals(1920.0, t.tickAtSeconds(t.secondsAt(1920)), 1e-7);
    }

    @Test
    void inverseRoundTripAndMonotonic() {
        TempoMap t = complex();
        double prev = -1;
        for (int tick = 0; tick <= 12000; tick += 7) {
            double s = t.secondsAt(tick);
            assertTrue(s > prev, "seconds not increasing at " + tick);
            prev = s;
            assertEquals(tick, t.tickAtSeconds(s), 1e-6, "tick " + tick);
        }
        double prevTick = -1;
        for (int i = 0; i < 1500; i++) {
            double tk = t.tickAtSeconds(i * 0.013);
            assertTrue(tk > prevTick, "ticks not increasing at " + i);
            prevTick = tk;
        }
    }

    @Test
    void negativeValuesExtrapolate() {
        TempoMap t = TempoMap.constant(12000);
        assertEquals(-0.5, t.secondsAt(-480), EPS);
        assertEquals(-480.0, t.tickAtSeconds(-0.5), EPS);
    }

    @Test
    void isConstantDetectsRealChangesOnly() {
        assertTrue(TempoMap.builder().point(0, 12000).point(960, 12000).build().isConstant());
        assertTrue(TempoMap.builder().ramp(0, 480, 12000, 12000).build().isConstant());
        assertFalse(complex().isConstant());
        assertFalse(TempoMap.builder().ramp(0, 480, 12000, 12001).build().isConstant());
    }

    @Test
    void invalidMapsRejected() {
        assertThrows(IllegalArgumentException.class, () -> TempoMap.constant(0));
        assertThrows(IllegalArgumentException.class, () -> TempoMap.builder().point(-1, 12000).build());
        assertThrows(IllegalArgumentException.class, () -> TempoMap.builder().ramp(100, 100, 6000, 12000).build());
        assertThrows(IllegalArgumentException.class, () -> TempoMap.builder().ramp(0, 480, 0, 12000).build());
        assertThrows(IllegalArgumentException.class,
                () -> TempoMap.builder().ramp(0, 960, 6000, 12000).ramp(480, 1440, 6000, 9000).build());
        assertThrows(IllegalArgumentException.class,
                () -> TempoMap.builder().ramp(0, 960, 6000, 12000).point(500, 9000).build());
        assertThrows(IllegalArgumentException.class, () -> TempoMap.builder().point(0, 6000).point(0, 9000).build());
        assertThrows(IllegalArgumentException.class,
                () -> TempoMap.builder().point(0, 6000).ramp(0, 480, 6000, 9000).build());
        assertDoesNotThrow(() -> TempoMap.builder().ramp(0, 960, 6000, 12000).point(960, 9000).build());
    }

    @Test
    void equalityIgnoresInsertionOrder() {
        TempoMap a = TempoMap.builder().point(960, 6000).point(0, 12000).build();
        TempoMap b = TempoMap.builder().point(0, 12000).point(960, 6000).build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(List.of(new TempoMap.Point(0, 12000), new TempoMap.Point(960, 6000)), a.points());
        assertNotEquals(a, TempoMap.constant(12000));
    }
}
