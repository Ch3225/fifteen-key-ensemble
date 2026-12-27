package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.play.PlaybackPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link Score#playEndTick()}：播到最后一个事件所在小节的末尾；播放计划的长度与它一致。 */
class PlayEndTest {
    private static final int Q = 480, W = 1920;

    private static Score score(TimeSigMap sigs, Event... events) {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), sigs, KeySigMap.C_MAJOR, List.of(p));
    }

    private static void assertPlayEnd(int tick, Score s) {
        assertEquals(tick, s.playEndTick());
        assertEquals(s.tempo().secondsAt(tick), PlaybackPlan.of(s, new int[]{0}).durationSeconds(), 1e-12);
    }

    @Test
    void emptyScoreIsZero() {
        assertPlayEnd(0, score(TimeSigMap.COMMON));
    }

    @Test
    void oneQuarterRunsToTheBarLine() {
        assertPlayEnd(W, score(TimeSigMap.COMMON, ChordEvent.of(0, Q, 90, 60)));
    }

    @Test
    void fullBarDoesNotAddAnother() {
        assertPlayEnd(W, score(TimeSigMap.COMMON, ChordEvent.of(0, W, 90, 60)));
    }

    @Test
    void pickupOnly() {
        TimeSigMap sigs = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4)), Q);
        assertPlayEnd(Q, score(sigs, ChordEvent.of(0, Q, 90, 60)));
    }

    @Test
    void secondBarWithOneBeat() {
        assertPlayEnd(2 * W, score(TimeSigMap.COMMON, ChordEvent.of(0, W, 90, 60), ChordEvent.of(W, Q, 90, 62)));
    }
}
