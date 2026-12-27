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

/** 循环、暂停 / 继续的调度（lane PC）：循环长度、按遍调度、跨循环点、从某一遍的中间加入、暂停位置。 */
class LoopPlayTest {
    private static final int Q = 480;

    /** 3/4 拍：{@link #three} 的三个四分音符正好写满一小节。 */
    private static Score score(Part... parts) {
        TimeSigMap threeFour = new TimeSigMap(List.of(new TimeSigMap.Change(0, 3, 4)));
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), threeFour, KeySigMap.C_MAJOR, List.of(parts));
    }

    private static Part part(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    /** 三个四分音符 60/62/64，120 bpm：0 / 0.5 / 1.0 起音，各 0.5 s，全曲 1.5 s。 */
    private static PlaybackPlan three() {
        return PlaybackPlan.of(score(part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62),
                ChordEvent.of(2 * Q, Q, 90, 64))), new int[]{0});
    }

    private static final class Rec implements NoteSink {
        final List<String> log = new ArrayList<>();
        final List<Double> onTimes = new ArrayList<>();
        double now;
        int ons, offs;

        @Override
        public void noteOn(int cueId, int part, int instrument, int midi, int velocity) {
            ons++;
            onTimes.add(now);
            log.add("on " + midi);
        }

        @Override
        public void noteOff(int cueId) {
            offs++;
            log.add("off " + cueId);
        }
    }

    /** 以 step 秒的步长从 from 走到 to，记下每个事件交给 sink 时的时钟。 */
    private static void run(CuePlayer p, Rec r, double from, double to, double step) {
        for (int i = 1; from + i * step <= to + 1e-9; i++) {
            r.now = from + i * step;
            p.advance(r.now, r);
        }
    }

    @Test
    void lengthAndPositionMath() {
        assertEquals(1, LoopMath.lengthTicks(0));
        assertEquals(20, LoopMath.lengthTicks(1.0));
        assertEquals(21, LoopMath.lengthTicks(1.01));
        assertEquals(30, LoopMath.lengthTicks(1.5));
        assertEquals(7, LoopMath.positionTicks(7, 0));
        assertEquals(7, LoopMath.positionTicks(7, 30));
        assertEquals(7, LoopMath.positionTicks(67, 30));
        assertEquals(0, LoopMath.positionTicks(60, 30));
        assertEquals(-12, LoopMath.positionTicks(-12, 30)); // 预备期原样
        assertEquals(2, LoopMath.passOf(67, 30));
        assertEquals(0, LoopMath.passOf(67, 0));
        assertEquals(0, LoopMath.passOf(-3, 30));
    }

    @Test
    void loopsEveryPassFromTheStart() {
        PlaybackPlan plan = three();
        assertEquals(1.5, plan.durationSeconds(), 1e-12);
        CuePlayer p = new CuePlayer(plan);
        p.setLoop(1.5);
        p.seek(0);
        Rec r = new Rec();
        r.now = 0;
        p.advance(0, r);
        run(p, r, 0, 4.4, 0.01);
        // 4.4 秒 = 第 0、1 遍完整（各 3 个音）+ 第 2 遍的 0 / 0.5 / 1.0 + 4.4 − 3.0 = 1.4：三个音都已起
        assertEquals(9, r.ons);
        assertEquals(2, p.pass());
        // 每遍的起音时刻 = k × 1.5 + {0, .5, 1.0}（10 ms 步长，所以误差 < 10 ms）
        double[] expected = {0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5, 4.0};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], r.onTimes.get(i), 0.0101, "on #" + i);
        }
        assertFalse(p.isFinished(100), "looping never finishes by itself");
        p.stop(r);
        assertTrue(p.isFinished(0));
        assertEquals(0, p.soundingCount());
        assertEquals(r.ons, r.offs);
    }

    @Test
    void noteEndingAtTheLoopPointIsReleasedBeforeTheNextPassStarts() {
        PlaybackPlan plan = three();
        CuePlayer p = new CuePlayer(plan);
        p.setLoop(1.5);
        p.seek(0);
        Rec r = new Rec();
        p.advance(1.2, r); // 第三个音（1.0–1.5）正在响
        assertEquals(1, p.soundingCount());
        p.advance(1.5, r); // 恰好在循环点：先松开，再起第 1 遍的第一个音
        assertEquals(List.of("on 60", "off 0", "on 62", "off 1", "on 64", "off 2", "on 60"), r.log);
        assertEquals(1, p.soundingCount());
        assertEquals(1, p.pass());
        assertEquals(1.5, p.position(), 0);
    }

    @Test
    void loopLongerThanThePieceLeavesASilentGap() {
        PlaybackPlan plan = three();
        CuePlayer p = new CuePlayer(plan);
        p.setLoop(1.55); // 31 tick
        p.seek(0);
        Rec r = new Rec();
        p.advance(1.54, r);
        assertEquals(3, r.ons);
        assertEquals(0, p.soundingCount());
        p.advance(1.549, r);
        assertEquals(3, r.ons, "silence until the next pass");
        p.advance(1.55, r);
        assertEquals(4, r.ons);
    }

    @Test
    void oneBigStepGivesTheSameEventsAsSmallSteps() {
        PlaybackPlan plan = three();
        CuePlayer a = new CuePlayer(plan);
        a.setLoop(1.5);
        a.seek(0);
        Rec ra = new Rec();
        a.advance(0, ra);
        run(a, ra, 0, 10.0, 0.05);
        CuePlayer b = new CuePlayer(plan);
        b.setLoop(1.5);
        b.seek(0);
        Rec rb = new Rec();
        b.advance(10.0, rb);
        assertEquals(ra.log, rb.log);
        // 10 / 1.5 = 6.67 → 第 6 遍
        assertEquals(6, b.pass());
    }

    @Test
    void joiningInTheMiddleOfALaterPass() {
        // 晚进来的人：服务端进度 4.0 s（第 2 遍的 1.0 处）→ 只有第 2 遍的第三个音（4.0）之后的事件
        PlaybackPlan plan = three();
        CuePlayer p = new CuePlayer(plan);
        p.setLoop(1.5);
        p.seek(4.0);
        assertEquals(2, p.pass());
        Rec r = new Rec();
        p.advance(4.0, r);
        assertEquals(List.of("on 64"), r.log, "onset exactly at the seek position is played, earlier ones are not");
        p.advance(4.6, r); // 1.5 的倍数 4.5：这个音松开，第 3 遍开始
        assertEquals(List.of("on 64", "off 2", "on 60"), r.log);
        assertEquals(3, p.pass());
    }

    @Test
    void seekBeforeStartOfLoopRun() {
        // 预备期（负位置）：不算第 −1 遍
        PlaybackPlan plan = three();
        CuePlayer p = new CuePlayer(plan);
        p.setLoop(1.5);
        p.seek(-2.0);
        assertEquals(0, p.pass());
        Rec r = new Rec();
        p.advance(-0.5, r);
        assertEquals(0, r.ons);
        p.advance(0.0, r);
        assertEquals(1, r.ons);
    }

    @Test
    void loopShorterThanThePieceIsRejected() {
        CuePlayer p = new CuePlayer(three());
        assertThrows(IllegalArgumentException.class, () -> p.setLoop(1.4));
        assertThrows(IllegalArgumentException.class, () -> p.setLoop(-1));
        assertThrows(IllegalArgumentException.class, () -> p.setLoop(Double.NaN));
        p.setLoop(1.5); // 恰好等于
        p.setLoop(0); // 关闭
        assertEquals(0, p.loopSeconds());
    }

    @Test
    void setLoopWhileSoundingIsRejected() {
        CuePlayer p = new CuePlayer(three());
        Rec r = new Rec();
        p.advance(0.1, r);
        assertThrows(IllegalStateException.class, () -> p.setLoop(1.5));
        p.stop(r);
        p.setLoop(1.5);
    }

    @Test
    void withoutLoopNothingChanges() {
        CuePlayer p = new CuePlayer(three());
        Rec r = new Rec();
        p.advance(5.0, r);
        assertEquals(3, r.ons);
        assertTrue(p.isFinished(1.5));
        assertEquals(0, p.pass());
    }

    @Test
    void pauseAndResumeAtTheSamePosition() {
        // 暂停 = 停止并记下位置 0.7 s；继续 = 新播放器 seek(0.7)：第三个音（1.0）照常响，
        // 暂停时正在响的第二个音（0.5–1.0）不补发（与“起音早于该位置的音不补发”一致）
        PlaybackPlan plan = three();
        CuePlayer first = new CuePlayer(plan);
        Rec r1 = new Rec();
        first.advance(0.7, r1);
        assertEquals(2, r1.ons);
        first.stop(r1);
        assertEquals(r1.ons, r1.offs);
        CuePlayer second = new CuePlayer(plan);
        second.seek(0.7);
        Rec r2 = new Rec();
        second.advance(0.9, r2);
        assertEquals(0, r2.ons);
        second.advance(1.0, r2);
        assertEquals(List.of("on 64"), r2.log);
        second.advance(1.5, r2);
        assertTrue(second.isFinished(1.5));
        assertEquals(r2.ons, r2.offs);
    }

    @Test
    void pausedPositionInsideALoopedRunResumesInTheSamePass() {
        // 循环里暂停在 4.0 s（第 2 遍 1.0 处）→ 服务端记 positionTicks = 80 % 30 = 20 tick = 1.0 s；
        // 继续时按 20 tick 开始，位置 1.0 s：第 0 遍的第三个音在 1.0 响
        long loopTicks = LoopMath.lengthTicks(three().durationSeconds());
        long pos = LoopMath.positionTicks(80, loopTicks);
        assertEquals(20, pos);
        CuePlayer p = new CuePlayer(three());
        p.setLoop(loopTicks / 20.0);
        p.seek(pos / 20.0);
        Rec r = new Rec();
        p.advance(pos / 20.0, r);
        assertEquals(List.of("on 64"), r.log);
    }

    /** 播放中改循环设置：正在响的音照常松开，关循环后把当前这一遍放完就结束；开循环后继续循环。 */
    @Test
    void rebaseLoopKeepsSoundingNotes() {
        CuePlayer p = new CuePlayer(three());
        p.setLoop(1.5);
        p.seek(0);
        Rec r = new Rec();
        r.now = 0;
        p.advance(0, r);
        run(p, r, 0, 1.75, 0.05); // 第 1 遍进行中：第 2 遍的第一个音（0 s 起）已响，0.25 s 处
        assertEquals(1, p.pass());
        double clock = 1.75 - p.pass() * p.loopSeconds(); // 调用方的时钟同样折回
        p.rebaseLoop(0);
        assertEquals(0, p.pass());
        assertEquals(0, p.loopSeconds());
        int offsBefore = r.offs;
        run(p, r, clock, 10, 0.05);
        assertTrue(p.isFinished(10), "关循环：当前这一遍放完就结束");
        assertEquals(r.ons, r.offs, "每个起音都有松开");
        assertTrue(r.offs > offsBefore, "正在响的音照常松开");
    }
}
