package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.editor.NearbyPlayhead.Source;
import io.github.ch3225.fifteenkey.core.score.Score;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 附近音乐盒的播放线（决策 #42）。 */
class NearbyPlayheadTest {
    private final Score open = UiFixtures.twinkle();
    private final NearbyPlayhead nearby = new NearbyPlayhead();

    private float expected(double seconds) {
        return (float) open.tempo().tickAtSeconds(seconds);
    }

    private float tick(Source... sources) {
        return nearby.tick(open, List.of(sources));
    }

    @Test
    void sameMusicGivesBoxPosition() {
        Score copy = UiFixtures.twinkle(); // 另一份内容相同的总谱
        assertNotSame(open, copy);
        assertEquals(expected(2.5), tick(new Source(copy, 2.5, 0)), 1e-3f);
    }

    @Test
    void differentPieceOrNothingGivesMinusOne() {
        assertEquals(-1f, tick(new Source(UiFixtures.threeParts(), 2.5, 0)));
        assertEquals(-1f, tick());
        assertEquals(-1f, nearby.tick(null, List.of(new Source(open, 1, 0))));
    }

    @Test
    void firstMatchingSourceWinsAndMissingScoreIsSkipped() {
        assertEquals(expected(1), tick(new Source(null, 3, 0), new Source(UiFixtures.threeParts(), 4, 0),
                new Source(UiFixtures.twinkle(), 1, 0), new Source(open, 2, 0)), 1e-3f);
    }

    @Test
    void aBoxPlayingAtAnotherSpeedIsStillRecognisedAndReadAtItsOwnSpeed() {
        // 决策 #65：认曲子看原谱（改过速度的那份和编辑中的不是“同一首”），秒数照实际的速度换成 tick
        Score copy = UiFixtures.twinkle();
        int half = io.github.ch3225.fifteenkey.core.play.Speed.defaultBpm(copy) / 2;
        Score slow = io.github.ch3225.fifteenkey.core.play.Speed.apply(copy, half);
        assertFalse(open.sameMusic(slow));
        double ratio = (double) io.github.ch3225.fifteenkey.core.play.Speed.defaultBpm(copy) / half;
        assertEquals(expected(3.0 / ratio), tick(new Source(copy, 3.0, 0, slow)), 1e-2f);
        // 循环：一遍的长度也是照慢速算的
        assertEquals(expected(1.5 / ratio), tick(new Source(copy, 2 * 40 + 1.5, 40, slow)), 1e-2f);
        // 没给实际在放的那一份（还没开始发声）：照编辑中的谱子算
        assertEquals(expected(2.5), tick(new Source(copy, 2.5, 0, null)), 1e-3f);
    }

    @Test
    void leadInStaysAtStart() {
        assertEquals(0f, tick(new Source(open, -1.5, 0)));
        assertEquals(0f, tick(new Source(open, -1.5, 20)));
    }

    @Test
    void loopingShowsPositionWithinPass() {
        assertEquals(expected(1.25), tick(new Source(open, 2 * 20 + 1.25, 20)), 1e-3f);
    }

    @Test
    void clampedToPlayEnd() {
        assertEquals((float) open.playEndTick(), tick(new Source(open, 1000, 0)));
    }

    @Test
    void cachedAnswerFollowsTheOpenScore() {
        List<Source> sources = List.of(new Source(UiFixtures.twinkle(), 2, 0));
        float first = nearby.tick(open, sources);
        assertEquals(first, nearby.tick(open, sources));
        assertEquals(-1f, nearby.tick(UiFixtures.threeParts(), sources)); // 换了编辑中的乐谱，缓存作废
        assertEquals(first, nearby.tick(open, sources));
    }
}
