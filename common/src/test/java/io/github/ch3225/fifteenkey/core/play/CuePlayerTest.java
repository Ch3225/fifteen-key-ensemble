package io.github.ch3225.fifteenkey.core.play;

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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CuePlayerTest {
    private static final int Q = 480;

    private static Score score(TempoMap tempo, Part... parts) {
        return new Score(new ScoreMeta("t", "", 1), tempo, TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(parts));
    }

    private static Score score(Part... parts) {
        return score(TempoMap.constant(12000), parts);
    }

    private static Part part(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    /** 记录器：每个事件一行 “on id part ins midi vel @t” / “off id @t”。 */
    private static final class Rec implements NoteSink {
        final List<String> log = new ArrayList<>();
        final Set<Integer> on = new HashSet<>();
        int ons, offs;
        double now;

        @Override
        public void noteOn(int cueId, int part, int instrument, int midi, int velocity) {
            assertTrue(on.add(cueId), "double noteOn " + cueId);
            ons++;
            log.add("on " + cueId + " p" + part + " i" + instrument + " m" + midi + " v" + velocity);
        }

        @Override
        public void noteOff(int cueId) {
            assertTrue(on.remove(cueId), "noteOff without noteOn " + cueId);
            offs++;
            log.add("off " + cueId);
        }
    }

    @Test
    void emptyScore() {
        PlaybackPlan plan = PlaybackPlan.of(score(), new int[]{0});
        assertEquals(0, plan.size());
        assertEquals(0.0, plan.durationSeconds());
        CuePlayer p = new CuePlayer(plan);
        Rec r = new Rec();
        p.advance(10, r);
        assertTrue(r.log.isEmpty());
        assertTrue(p.isFinished(0));
        assertEquals(0, PlaybackPlan.EMPTY.size());
        // 有声部但没有音
        PlaybackPlan p2 = PlaybackPlan.of(score(part()), new int[]{3});
        assertEquals(0, p2.size());
    }

    @Test
    void orderingOffsBeforeOnsAtEqualTimes() {
        // 同音高连续两个四分音符：0.5 s 处先松开第一个再起第二个
        Part a = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 70, 60));
        PlaybackPlan plan = PlaybackPlan.of(score(a), new int[]{5});
        assertEquals(2, plan.size());
        assertEquals(2.0, plan.durationSeconds(), 1e-12); // 播到小节末尾，不是最后一个音的结束
        PlaybackPlan.Cue c0 = plan.cue(0);
        assertEquals(0, c0.id());
        assertEquals(0.0, c0.onSeconds(), 1e-12);
        assertEquals(0.5, c0.offSeconds(), 1e-12);
        assertEquals(5, c0.instrument());
        assertEquals(90, c0.velocity());
        CuePlayer p = new CuePlayer(plan);
        Rec r = new Rec();
        p.advance(0, r);
        assertEquals(List.of("on 0 p0 i5 m60 v90"), r.log);
        p.advance(0.4999, r);
        assertEquals(1, r.log.size());
        p.advance(0.5, r);
        assertEquals(List.of("on 0 p0 i5 m60 v90", "off 0", "on 1 p0 i5 m60 v70"), r.log);
        assertFalse(p.isFinished(0.99));
        p.advance(1.0, r);
        assertEquals("off 1", r.log.get(3));
        assertFalse(p.isFinished(1.0), "音放完了，小节还没走完");
        assertTrue(p.isFinished(2.0));
        assertEquals(0, p.soundingCount());
    }

    @Test
    void bigStepStillInTimeOrder() {
        Part a = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64));
        CuePlayer p = new CuePlayer(PlaybackPlan.of(score(a), new int[]{0}));
        Rec r = new Rec();
        p.advance(100, r); // 一步走过全曲
        assertEquals(List.of("on 0 p0 i0 m60 v90", "off 0", "on 1 p0 i0 m62 v90", "off 1",
                "on 2 p0 i0 m64 v90", "off 2"), r.log);
    }

    @Test
    void chordsAndMultipleParts() {
        Part a = part(ChordEvent.of(0, 2 * Q, 80, 64, 60, 67));
        Part b = part(ChordEvent.of(0, Q, 60, 48), ChordEvent.of(Q, Q, 60, 43));
        PlaybackPlan plan = PlaybackPlan.of(score(a, b), new int[]{14, 10});
        assertEquals(5, plan.size());
        // 同一时刻：先声部 0（音高升序）再声部 1
        List<PlaybackPlan.Cue> cs = plan.cues();
        assertEquals(List.of(60, 64, 67, 48, 43), cs.stream().map(PlaybackPlan.Cue::midi).toList());
        assertEquals(List.of(14, 14, 14, 10, 10), cs.stream().map(PlaybackPlan.Cue::instrument).toList());
        for (int i = 0; i < cs.size(); i++) {
            assertEquals(i, cs.get(i).id());
        }
        CuePlayer p = new CuePlayer(plan);
        Rec r = new Rec();
        p.advance(0.0, r);
        assertEquals(4, r.ons);
        p.advance(0.5, r);
        assertEquals(List.of("off 3", "on 4 p1 i10 m43 v60"), r.log.subList(4, 6));
        p.advance(1.0, r);
        // 1.0 s 处 4 个音同时松开，按 id
        assertEquals(List.of("off 0", "off 1", "off 2", "off 4"), r.log.subList(6, 10));
        assertEquals(5, r.offs);
    }

    @Test
    void tiesAlreadyMerged() {
        NotePitch tied = new NotePitch(60, null, true, null);
        Part a = part(new ChordEvent(0, Q, List.of(tied), 90, null, null),
                new ChordEvent(Q, Q, List.of(NotePitch.of(60)), 50, null, null));
        PlaybackPlan plan = PlaybackPlan.of(score(a), new int[]{0});
        assertEquals(1, plan.size());
        assertEquals(1.0, plan.cue(0).offSeconds(), 1e-12);
        assertEquals(90, plan.cue(0).velocity()); // 起音的力度
        CuePlayer p = new CuePlayer(plan);
        Rec r = new Rec();
        p.advance(0.5, r);
        assertEquals(List.of("on 0 p0 i0 m60 v90"), r.log);
        p.advance(1.0, r);
        assertEquals(List.of("on 0 p0 i0 m60 v90", "off 0"), r.log);
    }

    @Test
    void tempoChangeAndRamp() {
        // 前 2 拍 120 bpm（0.5 s/拍），第 2 拍起 60 bpm（1 s/拍）
        TempoMap t = TempoMap.builder().point(0, 12000).point(2 * Q, 6000).build();
        Part a = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64),
                ChordEvent.of(3 * Q, Q, 90, 65));
        PlaybackPlan plan = PlaybackPlan.of(score(t, a), new int[]{0});
        assertEquals(0.5, plan.cue(1).onSeconds(), 1e-12);
        assertEquals(1.0, plan.cue(2).onSeconds(), 1e-12);
        assertEquals(2.0, plan.cue(3).onSeconds(), 1e-12);
        assertEquals(3.0, plan.durationSeconds(), 1e-12);
        // 渐变：秒数与 TempoMap.secondsAt 一致
        TempoMap ramp = TempoMap.builder().ramp(0, 4 * Q, 6000, 12000).build();
        PlaybackPlan rp = PlaybackPlan.of(score(ramp, a), new int[]{0});
        for (int i = 0; i < 4; i++) {
            assertEquals(ramp.secondsAt(i * Q), rp.cue(i).onSeconds(), 1e-12);
            assertEquals(ramp.secondsAt((i + 1) * Q), rp.cue(i).offSeconds(), 1e-12);
        }
        assertTrue(rp.cue(1).onSeconds() - rp.cue(0).onSeconds() > rp.cue(3).onSeconds() - rp.cue(2).onSeconds());
        CuePlayer p = new CuePlayer(rp);
        Rec r = new Rec();
        p.advance(ramp.secondsAt(2 * Q) - 1e-9, r);
        assertEquals(2, r.ons);
        p.advance(ramp.secondsAt(2 * Q), r);
        assertEquals(3, r.ons);
    }

    @Test
    void silentParts() {
        Part a = part(ChordEvent.of(0, Q, 90, 60));
        Part b = part(ChordEvent.of(0, 4 * Q, 90, 48));
        Part c = part(ChordEvent.of(0, Q, 90, 72));
        PlaybackPlan plan = PlaybackPlan.of(score(a, b, c), new int[]{-1, 3});
        assertEquals(1, plan.size()); // 声部 0 = -1，声部 2 数组不够长
        assertEquals(1, plan.cue(0).part());
        assertEquals(3, plan.cue(0).instrument());
        PlaybackPlan none = PlaybackPlan.of(score(a, b, c), null);
        assertEquals(0, none.size());
        // 长度仍是全曲长度（不演奏的声部也算）
        PlaybackPlan onlyA = PlaybackPlan.of(score(a, b), new int[]{0, -1});
        assertEquals(1, onlyA.size());
        assertEquals(2.0, onlyA.durationSeconds(), 1e-12);
    }

    @Test
    void seekIntoTheMiddle() {
        // 长音 0..2 s，短音每 0.5 s 一个
        Part a = part(ChordEvent.of(0, 4 * Q, 90, 48));
        Part b = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64),
                ChordEvent.of(3 * Q, Q, 90, 65));
        PlaybackPlan plan = PlaybackPlan.of(score(a, b), new int[]{1, 2});
        CuePlayer p = new CuePlayer(plan);
        p.seek(0.75);
        Rec r = new Rec();
        p.advance(0.75, r);
        assertTrue(r.log.isEmpty()); // 起音在 0.75 之前的长音、0.5 处的音都不补发
        p.advance(1.0, r);
        assertEquals(List.of("on 3 p1 i2 m64 v90"), r.log);
        p.advance(2.0, r);
        assertEquals(List.of("on 3 p1 i2 m64 v90", "off 3", "on 4 p1 i2 m65 v90", "off 4"), r.log);
        // 起音恰好在 seek 位置的音会发
        CuePlayer q = new CuePlayer(plan);
        q.seek(0.5);
        Rec r2 = new Rec();
        q.advance(0.5, r2);
        assertEquals(List.of("on 2 p1 i2 m62 v90"), r2.log);
        // 有音在响时 seek 抛异常
        assertThrows(IllegalStateException.class, () -> q.seek(0));
        q.stop(r2);
        q.seek(0);
        q.advance(0, r2);
        assertEquals(2, r2.on.size());
    }

    @Test
    void stopReleasesAll() {
        Part a = part(ChordEvent.of(0, 4 * Q, 90, 60, 64, 67));
        Part b = part(ChordEvent.of(Q, 4 * Q, 90, 48));
        CuePlayer p = new CuePlayer(PlaybackPlan.of(score(a, b), new int[]{0, 1}));
        Rec r = new Rec();
        p.advance(0.6, r);
        assertEquals(4, p.soundingCount());
        p.stop(r);
        assertEquals(0, p.soundingCount());
        assertTrue(r.on.isEmpty());
        assertEquals(4, r.offs);
        assertTrue(p.isFinished(0.6));
        p.advance(10, r); // stop 之后不再发声
        assertEquals(4, r.ons);
        p.stop(r); // 再 stop 一次无事
        assertEquals(4, r.offs);
    }

    @Test
    void clockGoingBackDoesNothing() {
        Part a = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62));
        CuePlayer p = new CuePlayer(PlaybackPlan.of(score(a), new int[]{0}));
        Rec r = new Rec();
        p.advance(0.6, r);
        int n = r.log.size();
        p.advance(0.1, r);
        assertEquals(n, r.log.size());
        assertEquals(0.6, p.position(), 1e-12);
        p.advance(Double.NaN, r);
        assertEquals(n, r.log.size());
    }

    @Test
    void countOnsBetween() {
        Part a = part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64, 67));
        PlaybackPlan plan = PlaybackPlan.of(score(a), new int[]{0});
        assertEquals(4, plan.countOnsBetween(0, 10));
        assertEquals(1, plan.countOnsBetween(0, 0.5));
        assertEquals(3, plan.countOnsBetween(0.5, 1.5));
        assertEquals(0, plan.countOnsBetween(2, 1));
    }

    @Test
    void veryLongScorePerformance() {
        // 4 个声部 × 每声部 50000 个八分音符（约 3.5 小时 @120 bpm），按 60 帧/秒一帧一帧走前 10 分钟，再跳到后面走完
        int perPart = 50_000;
        List<Part> parts = new ArrayList<>();
        for (int p = 0; p < 4; p++) {
            List<Event> ev = new ArrayList<>(perPart);
            for (int i = 0; i < perPart; i++) {
                ev.add(ChordEvent.of(i * 240, 240, 90, 48 + p * 12 + (i % 12)));
            }
            parts.add(part(ev.toArray(new Event[0])));
        }
        Score s = score(parts.toArray(new Part[0]));
        long t0 = System.nanoTime();
        PlaybackPlan plan = PlaybackPlan.of(s, new int[]{0, 1, 2, 3});
        long t1 = System.nanoTime();
        assertEquals(4 * perPart, plan.size());
        CuePlayer p = new CuePlayer(plan);
        Rec r = new Rec();
        for (int f = 0; f <= 600 * 60; f++) {
            p.advance(f / 60.0, r);
        }
        assertEquals(plan.countOnsBetween(0, 600 + 1e-9), r.ons);
        p.stop(r);
        p.seek(plan.durationSeconds() - 60);
        for (int f = 0; f <= 61 * 60; f++) {
            p.advance(plan.durationSeconds() - 60 + f / 60.0, r);
        }
        assertEquals(0, p.soundingCount());
        long t2 = System.nanoTime();
        double planMs = (t1 - t0) / 1e6, playMs = (t2 - t1) / 1e6;
        System.out.printf("long score: plan %.1f ms, play %.1f ms%n", planMs, playMs);
        assertTrue(planMs < 5000, "plan took " + planMs + " ms");
        assertTrue(playMs < 5000, "play took " + playMs + " ms");
    }
}
