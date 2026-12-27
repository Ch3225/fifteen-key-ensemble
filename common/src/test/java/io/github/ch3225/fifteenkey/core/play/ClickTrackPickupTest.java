package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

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

/** 有弱起小节的乐谱：预备拍 = 一个整小节减去弱起，拍子轨的小节线与乐谱真正的小节线对齐。 */
class ClickTrackPickupTest {
    private static final int Q = 480;

    private static Score lead(TimeSigMap sigs, int endTick, int bpm) {
        List<Event> ev = new ArrayList<>();
        ev.add(ChordEvent.of(0, endTick, 90, 60));
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, ev)));
        return new Score(new ScoreMeta("lead", "", 1), TempoMap.constant(bpm * 100), sigs, KeySigMap.C_MAJOR, List.of(p));
    }

    private static TimeSigMap sig(int num, int den, int pickup) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den)), pickup);
    }

    private static PlaybackPlan clicks(Score s) {
        return PlaybackPlan.of(s, new int[]{ClickTrack.CLICK_INSTRUMENT});
    }

    @Test
    void oneBeatPickupInFourFourCountsThreeBeats() {
        Score lead = lead(sig(4, 4, Q), Q + 4 * Q, 120);
        assertEquals(3 * Q, ClickTrack.countInTicks(lead));
        assertEquals(1.5, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(30, ClickTrack.leadInTicks(lead));
        assertEquals(3, ClickTrack.countInBeats(lead));
        assertEquals(12000, ClickTrack.countInBpm100(lead, 30));

        double piece = lead.tempo().secondsAt(5 * Q); // 2.5 s
        PlaybackPlan plan = clicks(ClickTrack.build(lead, 30, piece, true));
        // 预备 3 下 + 弱起那一拍（= 第 4 拍）+ 第 1 个整小节的 4 拍；第 2 小节起点（lead 2400）≥ piece 不再打
        double[] on = {0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5};
        assertEquals(on.length, plan.size());
        for (int i = 0; i < on.length; i++) {
            assertEquals(on[i], plan.cue(i).onSeconds(), 1e-9, "click " + i);
            // 重拍只在拍子轨的小节线上：0 s（预备拍的第 1 下）和 2.0 s（整小节的第 1 拍）
            boolean accent = i == 0 || i == 4;
            assertEquals(accent ? ClickTrack.ACCENT_MIDI : ClickTrack.NORMAL_MIDI, plan.cue(i).midi(), "accent " + i);
        }
        // 乐曲 tick 0（弱起的第一个音）在拍子轨上的时刻 = 预备拍长度 = 1.5 s
        assertEquals(1.5, plan.cue(3).onSeconds(), 1e-9);
        // 乐谱第一个整小节（lead tick 480）在拍子轨上 = 2.0 s，正好是拍子轨第二小节的起点
        Score track = ClickTrack.build(lead, 30, piece, true);
        assertEquals(2.0, track.tempo().secondsAt(track.timeSigs().measureStartTick(1)), 1e-9);
        assertEquals(1.5 + lead.tempo().secondsAt(Q), 2.0, 1e-9);
    }

    @Test
    void halfBeatPickupStartsOnTheOffBeat() {
        // 4/4，弱起一个八分音符（第 4 拍后半）：预备拍 3.5 拍，4 下（第 4 下在 1.5 s，弱起在 1.75 s）
        Score lead = lead(sig(4, 4, Q / 2), Q / 2 + 4 * Q, 120);
        assertEquals(7 * Q / 2, ClickTrack.countInTicks(lead));
        assertEquals(1.75, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(35, ClickTrack.leadInTicks(lead));
        assertEquals(4, ClickTrack.countInBeats(lead));
        PlaybackPlan plan = clicks(ClickTrack.build(lead, 35, lead.tempo().secondsAt(Q / 2 + 4 * Q), true));
        double[] on = {0, 0.5, 1.0, 1.5, 1.75 + 0.25, 1.75 + 0.75, 1.75 + 1.25, 1.75 + 1.75};
        // 弱起（八分）里没有整拍点；第一个整小节从 1.75 + 0.25 = 2.0 s 起
        assertEquals(on.length, plan.size());
        for (int i = 0; i < on.length; i++) assertEquals(on[i], plan.cue(i).onSeconds(), 1e-9, "click " + i);
        assertEquals(ClickTrack.ACCENT_MIDI, plan.cue(4).midi());
    }

    @Test
    void threeFourPickupAndNoClicksDuringPiece() {
        Score lead = lead(sig(3, 4, Q), Q + 3 * Q, 120);
        assertEquals(2 * Q, ClickTrack.countInTicks(lead));
        assertEquals(1.0, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(2, ClickTrack.countInBeats(lead));
        PlaybackPlan plan = clicks(ClickTrack.build(lead, 20, lead.tempo().secondsAt(4 * Q), false));
        assertEquals(2, plan.size());
        assertEquals(0.0, plan.cue(0).onSeconds(), 1e-9);
        assertEquals(0.5, plan.cue(1).onSeconds(), 1e-9);
        // 有拍子时：预备 2 下 + 弱起 1 下（第 3 拍）+ 第 1 个整小节 3 下
        PlaybackPlan with = clicks(ClickTrack.build(lead, 20, lead.tempo().secondsAt(4 * Q), true));
        assertEquals(6, with.size());
        assertEquals(1.0, with.cue(2).onSeconds(), 1e-9);
        assertEquals(ClickTrack.NORMAL_MIDI, with.cue(2).midi());
        assertEquals(1.5, with.cue(3).onSeconds(), 1e-9);
        assertEquals(ClickTrack.ACCENT_MIDI, with.cue(3).midi());
    }

    @Test
    void noPickupIsExactlyAsBefore() {
        Score lead = lead(TimeSigMap.COMMON, 4 * Q, 120);
        assertEquals(4 * Q, ClickTrack.countInTicks(lead));
        assertEquals(2.0, ClickTrack.countInSeconds(lead), 1e-12);
        assertEquals(4, ClickTrack.countInBeats(lead));
    }

    @Test
    void trackKeepsTheLeadTimeSignatureChangesAfterAPickup() {
        // 整小节 0、1 = 4/4，整小节 2 起 3/4；弱起 1 拍
        TimeSigMap sigs = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(2, 3, 4)), Q);
        Score lead = lead(sigs, Q + 2 * 4 * Q + 3 * Q, 120);
        Score track = ClickTrack.build(lead, ClickTrack.leadInTicks(lead), lead.tempo().secondsAt(lead.endTick()), true);
        // 拍子轨的第 k+1 小节 = 领奏总谱的整小节 k：整小节 2（3/4）在拍子轨里是第 3 小节
        assertEquals(4, track.timeSigs().changeAtMeasure(2).num());
        assertEquals(3, track.timeSigs().changeAtMeasure(3).num());
        // 3/4 小节的起点：拍子轨 tick = 领奏 tick + 预备拍音乐长度（3 拍）
        int leadStart = lead.timeSigs().measureStartTick(3);
        assertEquals(leadStart + 3 * Q, track.timeSigs().measureStartTick(3));
        assertEquals(0, track.pickupTicks());
    }
}
