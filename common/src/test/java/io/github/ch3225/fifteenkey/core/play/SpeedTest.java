package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 合奏音乐盒的播放速度（决策 #65）：用开头的 BPM 表示，0 = 原速；改速度 = 换一份速度表按比例改过的总谱。 */
class SpeedTest {
    private static final int Q = 480;

    private static Score score(TempoMap tempo) {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                ChordEvent.of(0, 4 * Q, 90, 60), ChordEvent.of(4 * Q, 4 * Q, 90, 62)))));
        return new Score(new ScoreMeta("t", "", 1), tempo, TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(p));
    }

    private static Score at(int bpm) {
        return score(TempoMap.constant(bpm * 100));
    }

    @Test
    void theDefaultIsTheOpeningTempoOfTheScore() {
        assertEquals(120, Speed.defaultBpm(at(120)));
        assertEquals(64, Speed.defaultBpm(score(TempoMap.constant(6350))), "63.5 四舍五入");
        assertEquals(120, Speed.defaultBpm(score(new TempoMap(List.of(), List.of()))), "没写速度的谱子是 120");
        assertEquals(60, Speed.defaultBpm(score(TempoMap.builder().point(0, 6000).point(4 * Q, 12000).build())), "看开头");
    }

    @Test
    void theRangeIsHalfToDoubleTheDefault() {
        assertEquals(60, Speed.minBpm(at(120)));
        assertEquals(240, Speed.maxBpm(at(120)));
        assertEquals(19, Speed.minBpm(at(38)));
        assertEquals(76, Speed.maxBpm(at(38)));
        assertEquals(32, Speed.minBpm(at(63)), "31.5 往上取");
        assertEquals(126, Speed.maxBpm(at(63)));
    }

    @Test
    void storedValuesAreClampedAndTheDefaultIsZero() {
        Score s = at(120);
        assertEquals(0, Speed.normalize(s, 0));
        assertEquals(0, Speed.normalize(s, -5));
        assertEquals(0, Speed.normalize(s, 120), "等于原速就记成 0");
        assertEquals(100, Speed.normalize(s, 100));
        assertEquals(60, Speed.normalize(s, 10));
        assertEquals(240, Speed.normalize(s, 999));
        assertEquals(120, Speed.effectiveBpm(s, 0));
        assertEquals(100, Speed.effectiveBpm(s, 100));
    }

    @Test
    void aStepIsFourAndLandsOnMultiplesOfFour() {
        Score s = at(132);
        assertEquals(136, Speed.step(s, 0, 1, false));
        assertEquals(140, Speed.step(s, 136, 1, false));
        assertEquals(128, Speed.step(s, 0, -1, false));
        assertEquals(124, Speed.step(s, 128, -1, false));
        assertEquals(0, Speed.step(s, 136, -1, false), "回到原速 = 0");
        assertEquals(0, Speed.step(s, 128, 1, false));
        // 细调过的值，粗调时回到 4 的倍数上
        assertEquals(140, Speed.step(s, 137, 1, false));
        assertEquals(136, Speed.step(s, 137, -1, false));
    }

    @Test
    void steppingStopsAtADefaultThatIsNotAMultipleOfFour() {
        Score s = at(90);
        assertEquals(92, Speed.step(s, 0, 1, false));
        assertEquals(88, Speed.step(s, 0, -1, false));
        assertEquals(0, Speed.step(s, 88, 1, false), "从 88 往上先停在原速 90");
        assertEquals(0, Speed.step(s, 92, -1, false), "从 92 往下先停在原速 90");
        assertEquals(96, Speed.step(s, 92, 1, false));
        assertEquals(84, Speed.step(s, 88, -1, false));
    }

    @Test
    void shiftStepsByOne() {
        Score s = at(90);
        assertEquals(91, Speed.step(s, 0, 1, true));
        assertEquals(89, Speed.step(s, 0, -1, true));
        assertEquals(0, Speed.step(s, 91, -1, true));
        assertEquals(0, Speed.step(s, 89, 1, true));
        assertEquals(93, Speed.step(s, 92, 1, true));
    }

    @Test
    void stepsStopAtTheEndsOfTheRange() {
        Score s = at(90); // 45 ~ 180
        assertEquals(45, Speed.step(s, 48, -1, false), "44 出了范围，停在 45");
        assertEquals(45, Speed.step(s, 45, -1, false));
        assertEquals(45, Speed.step(s, 45, -1, true));
        assertEquals(48, Speed.step(s, 45, 1, false));
        assertEquals(180, Speed.step(s, 180, 1, false));
        assertEquals(180, Speed.step(s, 179, 1, true));
        assertEquals(180, Speed.step(s, 178, 1, false));
    }

    @Test
    void slowerThanTheDefaultIsSlowed() {
        Score s = at(120);
        assertFalse(Speed.slowed(s, 0));
        assertFalse(Speed.slowed(s, 120));
        assertFalse(Speed.slowed(s, 132));
        assertTrue(Speed.slowed(s, 119));
        assertTrue(Speed.slowed(s, 1), "夹到 60，还是慢");
    }

    @Test
    void theDefaultSpeedGivesBackTheSameScore() {
        Score s = at(120);
        assertSame(s, Speed.apply(s, 0));
        assertSame(s, Speed.apply(s, 120));
    }

    @Test
    void aConstantTempoIsReplaced() {
        Score s = at(120);
        Score fast = Speed.apply(s, 240);
        assertEquals(24000, fast.tempo().initialBpm100());
        assertEquals(s.tempo().secondsAt(8 * Q) / 2, fast.tempo().secondsAt(8 * Q), 1e-12);
        assertSame(s.parts(), fast.parts(), "音符不动");
        assertEquals(s.timeSigs(), fast.timeSigs());
        assertEquals(PlaybackPlan.of(s, new int[]{0}).durationSeconds() / 2,
                PlaybackPlan.of(fast, new int[]{0}).durationSeconds(), 1e-9);
        Score slow = Speed.apply(s, 60);
        assertEquals(6000, slow.tempo().initialBpm100());
        assertEquals(LeadIn.seconds(s) * 2, LeadIn.seconds(slow), 1e-12, "开头的空小节也跟着变长");
        assertEquals(2 * new MeasureTicks(s).start(1), new MeasureTicks(slow).start(1), "按小节跳转的位置跟着变");
    }

    @Test
    void tempoChangesInsideThePieceKeepTheirProportions() {
        TempoMap t = TempoMap.builder().point(0, 6000).ramp(2 * Q, 4 * Q, 6000, 12000).point(6 * Q, 9000).build();
        Score s = score(t);
        Score x = Speed.apply(s, 90); // 原速 60 → 90，1.5 倍
        assertEquals(9000, x.tempo().initialBpm100());
        assertEquals(List.of(new TempoMap.Point(0, 9000), new TempoMap.Point(6 * Q, 13500)), x.tempo().points());
        assertEquals(List.of(new TempoMap.Ramp(2 * Q, 4 * Q, 9000, 18000)), x.tempo().ramps());
        for (int tick : new int[]{Q, 3 * Q, 5 * Q, 8 * Q}) {
            assertEquals(s.tempo().secondsAt(tick) / 1.5, x.tempo().secondsAt(tick), 1e-9, "tick " + tick);
        }
    }

    @Test
    void aScoreWithoutATempoMarkCanBeChangedToo() {
        Score s = score(new TempoMap(List.of(), List.of()));
        Score x = Speed.apply(s, 60);
        assertEquals(6000, x.tempo().initialBpm100());
        assertEquals(2 * s.tempo().secondsAt(4 * Q), x.tempo().secondsAt(4 * Q), 1e-12);
    }

    @Test
    void outOfRangeValuesAreClampedBeforeTheyAreApplied() {
        Score s = at(120);
        assertEquals(24000, Speed.apply(s, 100000).tempo().initialBpm100());
        assertEquals(6000, Speed.apply(s, 1).tempo().initialBpm100());
    }
}
