package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreCodec;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 节拍器拍子轨与“将来开始 / 中途加入”的时间计算。 */
class ClickTrackTest {
    private static final int Q = 480;

    private static Score lead(TempoMap tempo, TimeSigMap sigs, int endTick) {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, endTick, 90, 60)))));
        return new Score(new ScoreMeta("lead", "", 1), tempo, sigs, KeySigMap.C_MAJOR, List.of(p));
    }

    private static PlaybackPlan clicks(Score s) {
        return PlaybackPlan.of(s, new int[]{ClickTrack.CLICK_INSTRUMENT});
    }

    @Test
    void countInFourFourAt120() {
        Score lead = lead(TempoMap.constant(12000), TimeSigMap.COMMON, 4 * Q);
        assertEquals(2.0, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(40, ClickTrack.leadInTicks(lead));
        assertEquals(4, ClickTrack.countInBeats(lead));
        Score track = ClickTrack.build(lead, 40, 0, false);
        PlaybackPlan plan = clicks(track);
        assertEquals(4, plan.size());
        double[] on = {0, 0.5, 1.0, 1.5};
        for (int i = 0; i < 4; i++) {
            PlaybackPlan.Cue c = plan.cue(i);
            assertEquals(on[i], c.onSeconds(), 1e-9);
            assertEquals(i == 0 ? ClickTrack.ACCENT_MIDI : ClickTrack.NORMAL_MIDI, c.midi());
            assertEquals(ClickTrack.CLICK_INSTRUMENT, c.instrument());
        }
        // 休止尾巴落进下一小节，拍子轨播到那一小节末尾：预备拍 2 s + 一小节 2 s
        assertEquals(4.0, plan.durationSeconds(), 1e-9);
    }

    @Test
    void countInIsStretchedToWholeTicks() {
        // 90 bpm 4/4：一小节 2.6667 s = 53.33 tick → 53 tick；预备拍速度微调，小节正好 2.65 s
        Score lead = lead(TempoMap.constant(9000), TimeSigMap.COMMON, 8 * Q);
        assertEquals(53, ClickTrack.leadInTicks(lead));
        Score track = ClickTrack.build(lead, 53, 4.0, true);
        double countIn = track.tempo().secondsAt(4 * Q);
        assertEquals(2.65, countIn, 1e-3);
        // 第 1 小节起与领奏总谱对齐：曲中第 k 拍的拍子 = 预备拍长度 + 领奏总谱第 k 拍的秒数
        PlaybackPlan plan = clicks(track);
        assertEquals(4 + 6, plan.size()); // 预备 4 下 + 4 秒内 90 bpm 的 6 下（0, .667, …, 3.333）
        for (int k = 0; k < 6; k++) {
            assertEquals(countIn + lead.tempo().secondsAt(k * Q), plan.cue(4 + k).onSeconds(), 1e-9);
        }
        // 与服务端时间线的误差 < 1 毫秒
        assertEquals(53 / 20.0, countIn, 1e-3);
    }

    @Test
    void threeFourWithTempoChangeAndClicksDuringPiece() {
        // 3/4，120 bpm，第 2 小节（tick 1440）起 60 bpm；领奏 3 小节
        TempoMap t = TempoMap.builder().point(0, 12000).point(3 * Q, 6000).build();
        TimeSigMap sigs = new TimeSigMap(List.of(new TimeSigMap.Change(0, 3, 4)));
        Score lead = lead(t, sigs, 9 * Q);
        assertEquals(1.5, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(30, ClickTrack.leadInTicks(lead));
        assertEquals(3, ClickTrack.countInBeats(lead));
        double piece = lead.tempo().secondsAt(9 * Q); // 1.5 + 6 = 7.5 s
        assertEquals(7.5, piece, 1e-12);
        Score track = ClickTrack.build(lead, 30, piece, true);
        PlaybackPlan plan = clicks(track);
        List<Double> on = new ArrayList<>();
        List<Integer> midi = new ArrayList<>();
        for (PlaybackPlan.Cue c : plan.cues()) {
            on.add(c.onSeconds());
            midi.add(c.midi());
        }
        // 预备 3 下（0, .5, 1）；曲中：1.5 + {0, .5, 1, 1.5, 2.5, 3.5, 4.5, 5.5, 6.5}
        double[] expect = {0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0};
        assertEquals(expect.length, on.size(), "clicks " + on);
        for (int i = 0; i < expect.length; i++) {
            assertEquals(expect[i], on.get(i), 1e-9, "click " + i);
        }
        // 重拍：每小节第一下（预备 0、曲中第 0、3、6 拍）
        int a = ClickTrack.ACCENT_MIDI, n = ClickTrack.NORMAL_MIDI;
        assertEquals(List.of(a, n, n, a, n, n, a, n, n, a, n, n), midi);
        // 休止尾巴落进领奏的第 4 小节：预备拍 1.5 s + 领奏 12 拍 10.5 s
        assertEquals(12.0, plan.durationSeconds(), 1e-9);
    }

    @Test
    void timeSignatureChangeAndRampAreFollowed() {
        // 4/4 一小节后改 6/8；120 bpm 渐变到 60 bpm（tick 0..1920）
        TempoMap t = TempoMap.builder().ramp(0, 4 * Q, 12000, 6000).build();
        TimeSigMap sigs = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(1, 6, 8)));
        Score lead = lead(t, sigs, 7 * Q);
        int lead20 = ClickTrack.leadInTicks(lead);
        double piece = lead.tempo().secondsAt(7 * Q);
        Score track = ClickTrack.build(lead, lead20, piece, true);
        PlaybackPlan plan = clicks(track);
        double countIn = lead20 / 20.0;
        // 预备 4 下 + 第 0 小节 4 下 + 第 1 小节 6 下八分
        assertEquals(4 + 4 + 6, plan.size());
        for (int k = 0; k < 4; k++) {
            assertEquals(countIn + t.secondsAt(k * Q), plan.cue(4 + k).onSeconds(), 1e-3);
        }
        for (int k = 0; k < 6; k++) {
            assertEquals(countIn + t.secondsAt(4 * Q + k * Q / 2), plan.cue(8 + k).onSeconds(), 1e-3);
            assertEquals(k == 0 ? ClickTrack.ACCENT_MIDI : ClickTrack.NORMAL_MIDI, plan.cue(8 + k).midi());
        }
    }

    @Test
    void noClicksDuringPieceStillCoversThePiece() {
        Score lead = lead(TempoMap.constant(12000), TimeSigMap.COMMON, 16 * Q);
        Score track = ClickTrack.build(lead, 40, 8.0, false);
        PlaybackPlan plan = clicks(track);
        assertEquals(4, plan.size());
        // 预备拍 2 s + 曲子 8 s（4 小节）+ 尾巴落进的第 5 小节 2 s
        assertEquals(12.0, plan.durationSeconds(), 1e-9);
        // 编码后再解码不变（客户端从服务端拿这份临时总谱）
        assertEquals(track, ScoreCodec.decode(ScoreCodec.encode(track)));
    }

    @Test
    void leadInAndJoinPositions() {
        // 参加者的进度 = 拍子轨进度 − 预备拍：预备拍期间为负（一起等），之后为正（从当前位置接着进来）
        assertEquals(-40, ClickTrack.joinStartTicks(0, 40));
        assertEquals(-15, ClickTrack.joinStartTicks(25, 40));
        assertEquals(0, ClickTrack.joinStartTicks(40, 40));
        assertEquals(60, ClickTrack.joinStartTicks(100, 40));
        assertThrows(IllegalArgumentException.class, () -> ClickTrack.build(
                lead(TempoMap.constant(12000), TimeSigMap.COMMON, Q), 0, 1, false));
    }

    @Test
    void playerWaitsThroughLeadInThenStartsExactly() {
        // 客户端：收到 elapsedTicks = −20 的开始（还有 1 秒）→ 位置 −1.0；等到 0 时第一个音起音，不早也不晚
        Part a = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62)))));
        Score s = new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(a));
        CuePlayer p = new CuePlayer(PlaybackPlan.of(s, new int[]{0}));
        List<String> log = new ArrayList<>();
        NoteSink sink = new NoteSink() {
            @Override
            public void noteOn(int cueId, int part, int instrument, int midi, int velocity) {
                log.add("on " + midi);
            }

            @Override
            public void noteOff(int cueId) {
                log.add("off " + cueId);
            }
        };
        p.seek(-20 / 20.0);
        p.advance(-0.5, sink);
        p.advance(-1e-6, sink);
        assertTrue(log.isEmpty(), "nothing during the lead-in");
        assertFalse(p.isFinished(-0.5));
        p.advance(0, sink);
        assertEquals(List.of("on 60"), log);
        // 中途加入：从 0.5 s（+10 tick）开始，0.5 处的音会发，0 处的不补发
        CuePlayer late = new CuePlayer(PlaybackPlan.of(s, new int[]{0}));
        late.seek(10 / 20.0);
        log.clear();
        late.advance(0.5, sink);
        assertEquals(List.of("on 62"), log);
    }
}
