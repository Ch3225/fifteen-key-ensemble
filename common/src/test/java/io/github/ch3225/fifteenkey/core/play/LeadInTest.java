package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.follow.FollowTrack;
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

/** 自己从头播放时第一个音之前空两小节（决策 #66）；节拍器的预备拍仍是一小节。 */
class LeadInTest {
    private static final int Q = 480;

    private static Score score(TimeSigMap sigs, TempoMap tempo) {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(ChordEvent.of(0, 8 * Q, 90, 60)))));
        return new Score(new ScoreMeta("t", "", 1), tempo, sigs, KeySigMap.C_MAJOR, List.of(p));
    }

    private static TimeSigMap sig(int num, int den, int pickup) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den)), pickup);
    }

    @Test
    void twoWholeMeasuresWithoutAPickup() {
        Score s = score(TimeSigMap.COMMON, TempoMap.constant(12000)); // 4/4，120：一小节 2 秒
        assertEquals(2, LeadIn.MEASURES);
        assertEquals(8 * Q, LeadIn.musicTicks(s));
        assertEquals(4.0, LeadIn.seconds(s), 1e-12);
        assertEquals(80, LeadIn.serverTicks(s));
        assertEquals(4.0, new FollowTrack(s).leadSeconds(), 1e-12, "自己放谱子跟弹用的是同一个长度");
    }

    @Test
    void aPickupIsTakenOffSoItLandsOnItsOwnBeat() {
        Score s = score(sig(3, 4, Q), TempoMap.constant(9000)); // 3/4，90，弱起一拍
        assertEquals(2 * 3 * Q - Q, LeadIn.musicTicks(s));
        assertEquals(5 * 60.0 / 90, LeadIn.seconds(s), 1e-12);
        assertEquals(67, LeadIn.serverTicks(s));
        assertEquals(LeadIn.musicTicks(s), ClickTrack.countInTicks(s) + 3 * Q, "比节拍器的预备拍正好多一个整小节");
    }

    @Test
    void theOpeningTempoCountsEvenIfThePieceChangesTempoLater() {
        // 第二小节起变快：空出来的两小节在乐曲之前，都按开头的速度
        TempoMap tempo = TempoMap.builder().point(0, 6000).point(4 * Q, 24000).build();
        Score s = score(TimeSigMap.COMMON, tempo);
        assertEquals(8.0, LeadIn.seconds(s), 1e-12);
        assertEquals(160, LeadIn.serverTicks(s));
    }

    @Test
    void sixEightCountsItsOwnMeasureLength() {
        Score s = score(sig(6, 8, 0), TempoMap.constant(12000)); // 6/8：一小节 3 个四分音符
        assertEquals(2 * 3 * Q, LeadIn.musicTicks(s));
        assertEquals(3.0, LeadIn.seconds(s), 1e-12);
    }
}
