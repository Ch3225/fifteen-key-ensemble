package io.github.ch3225.fifteenkey.core.follow;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.follow.FollowSession.Kind;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Source;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.State;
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
import java.util.function.IntPredicate;
import org.junit.jupiter.api.Test;

/**
 * 跟弹状态（120 bpm、4/4，一拍 0.5 秒，判定窗口 0.2 秒）。时间用传给 update 的纳秒推进，每步 0.05 秒。
 * FollowSession 有两个 static 记忆（声部、是否练习），所以每个测试用自己的 key，并显式设置模式。
 */
class FollowSessionTest {
    private static final int Q = 480;
    /** 按键编号 = MIDI − 21。 */
    private static final int C = 39, D = 41, E = 43, F = 44;
    private static final IntPredicate ALL = k -> true;

    private long now;

    private static Part part(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    private static Score score(Part... parts) {
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(parts));
    }

    /** C D E F 四个四分音符，正好一小节（2 秒）。 */
    private static Score scale() {
        return score(part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64),
                ChordEvent.of(3 * Q, Q, 90, 65)));
    }

    private static Source hand(String key, Score s) {
        return new Source(Kind.HAND, key, key, true, () -> s, false, 0, 0);
    }

    private static Source box(String key, Score s, double seconds, double loop) {
        return new Source(Kind.BOX, key, key, false, () -> s, false, seconds, loop);
    }

    private void step(FollowSession f, Source src, IntPredicate reachable) {
        f.update(now, List.of(src), 0, reachable);
    }

    private void run(FollowSession f, Source src, IntPredicate reachable, double seconds) {
        for (long i = Math.round(seconds / 0.05); i > 0; i--) {
            now += 50_000_000L;
            step(f, src, reachable);
        }
    }

    /** 自己放谱子时第一个音之前空出的时间：两个空小节（决策 #66），这里一小节 2 秒。 */
    private static final double LEAD = 4.0;

    /** 选好声部、设好模式、按下播放（前面有两个空小节，位置从 −LEAD 起）。 */
    private FollowSession started(Source src, boolean practice, IntPredicate reachable) {
        FollowSession f = new FollowSession();
        step(f, src, reachable);
        f.setPractice(practice);
        f.togglePlay();
        assertTrue(f.isRunning());
        return f;
    }

    @Test
    void realTimeHitAndMissed() {
        Source src = hand("follow-realtime", scale());
        FollowSession f = started(src, false, ALL);
        List<FollowTrack.Note> notes = f.track().notes();
        run(f, src, ALL, LEAD);
        assertTrue(f.press(C), "准点按下");
        assertEquals(State.HIT, f.state(0, notes.get(0)));
        run(f, src, ALL, 0.6);
        assertEquals(State.PENDING, f.state(0, notes.get(1)), "还在窗口内");
        run(f, src, ALL, 0.2);
        assertEquals(State.MISSED, f.state(0, notes.get(1)));
        assertFalse(f.press(D), "过了窗口不算");
        run(f, src, ALL, 0.1);
        assertTrue(f.press(E), "早 0.1 秒算对");
        assertEquals(State.HIT, f.state(0, notes.get(2)));
        run(f, src, ALL, 2.0);
        assertFalse(f.isRunning(), "到终点停下");
        assertFalse(f.isPlaying());
        assertEquals(0.0, f.position(), 1e-6, "放完回到开头");
    }

    @Test
    void practiceWaitsForTheWholeChord() {
        Source src = hand("follow-chord", score(part(ChordEvent.of(0, Q, 90, 60, 64), ChordEvent.of(Q, Q, 90, 62))));
        FollowSession f = started(src, true, ALL);
        run(f, src, ALL, LEAD + 1.0);
        assertTrue(f.isWaiting());
        assertEquals(0.0, f.position(), 1e-6);
        assertTrue(f.press(C));
        run(f, src, ALL, 0.5);
        assertTrue(f.isWaiting(), "和弦只弹了一个音");
        assertEquals(0.0, f.position(), 1e-6);
        assertTrue(f.press(E));
        run(f, src, ALL, 0.1);
        assertFalse(f.isWaiting());
        assertEquals(0.1, f.position(), 1e-6);
        run(f, src, ALL, 1.0);
        assertTrue(f.isWaiting(), "停在下一个音上");
        assertEquals(0.5, f.position(), 1e-6);
        assertTrue(f.press(D));
        run(f, src, ALL, 0.1);
        assertFalse(f.isWaiting());
    }

    @Test
    void practiceSkipsUnreachableKeys() {
        Source src = hand("follow-unreachable", scale());
        IntPredicate noD = k -> k != D;
        FollowSession f = started(src, true, noD);
        run(f, src, noD, LEAD + 0.5);
        assertTrue(f.press(C));
        run(f, src, noD, 1.5);
        assertTrue(f.isWaiting());
        assertEquals(1.0, f.position(), 1e-6, "越过够不着的 D，停在 E");
        assertTrue(f.press(E));
        run(f, src, noD, 0.6);
        assertTrue(f.press(F));
    }

    @Test
    void loopingBoxJudgesEveryPassAnew() {
        Score s = scale();
        FollowSession f = new FollowSession();
        step(f, box("follow-loop", s, 0, 2.0), ALL);
        List<FollowTrack.Note> notes = f.track().notes();
        assertTrue(f.press(C));
        assertEquals(State.HIT, f.state(0, notes.get(0)));
        step(f, box("follow-loop", s, 0.5, 2.0), ALL);
        assertTrue(f.press(D));
        step(f, box("follow-loop", s, 0.4, 2.0), ALL);
        assertEquals(State.HIT, f.state(0, notes.get(1)), "时钟微调不清掉");
        step(f, box("follow-loop", s, 1.9, 2.0), ALL);
        assertEquals(2, f.views().size());
        assertTrue(f.press(C), "下一遍的开头可以早一点弹");
        step(f, box("follow-loop", s, 2.0, 2.0), ALL);
        assertNotEquals(State.HIT, f.state(0, notes.get(1)), "上一遍的记录清掉");
        assertEquals(State.HIT, f.state(1, notes.get(0)), "提前弹的算在第二遍");
        assertEquals(State.PENDING, f.state(1, notes.get(1)), "第二遍重新算");
        step(f, box("follow-loop", s, 2.5, 2.0), ALL);
        assertTrue(f.press(D));
        step(f, box("follow-loop", s, 0.0, 2.0), ALL); // 往回跳：换了一次播放
        assertEquals(State.PENDING, f.state(0, notes.get(0)));
        assertEquals(State.PENDING, f.state(1, notes.get(0)));
        assertEquals(State.PENDING, f.state(1, notes.get(1)));
    }

    // ----------------------------------------------------------- 结算（只看中没中，决策 #63）

    /** 实时模式弹完 scale()：四个音在 0、0.5、1、1.5 秒（前面有 2 秒空小节），keys 里的键准点按下。 */
    private FollowSession.Result playScale(String key, boolean practice, IntPredicate reachable, int... keys) {
        Source src = hand(key, scale());
        FollowSession f = started(src, practice, reachable);
        run(f, src, reachable, LEAD);
        int[] order = {C, D, E, F};
        FollowSession.Result result = null;
        for (int i = 0; i < 4; i++) {
            for (int k : keys) {
                if (k == order[i]) {
                    f.press(k);
                }
            }
            for (int t = 0; t < 10; t++) {
                run(f, src, reachable, 0.05);
                FollowSession.Result r = f.takeResult();
                if (r != null) {
                    assertNull(result, "一遍只结算一次");
                    result = r;
                }
            }
        }
        run(f, src, reachable, 1.0);
        FollowSession.Result late = f.takeResult();
        if (late != null) {
            assertNull(result, "一遍只结算一次");
            result = late;
        }
        return result;
    }

    @Test
    void everyNoteHitIsAnAllHitResult() {
        FollowSession.Result r = playScale("tally-all", false, ALL, C, D, E, F);
        assertNotNull(r);
        assertEquals(4, r.notes());
        assertEquals(4, r.hit());
        assertTrue(r.allHit());
        assertFalse(r.practice());
        assertFalse(r.box());
        assertEquals("t", r.title());
        assertEquals(2.0, r.seconds(), 1e-6);
    }

    @Test
    void aMissedNoteIsCountedButNotHit() {
        FollowSession.Result r = playScale("tally-miss", false, ALL, C, E, F);
        assertNotNull(r);
        assertEquals(4, r.notes());
        assertEquals(3, r.hit());
        assertFalse(r.allHit());
    }

    @Test
    void wrongKeysDoNotMatter() {
        Source src = hand("tally-extra", scale());
        FollowSession f = started(src, false, ALL);
        run(f, src, ALL, LEAD);
        int[] order = {C, D, E, F};
        for (int i = 0; i < 4; i++) {
            f.press(order[i]);
            f.press(order[(i + 2) % 4]); // 多按一个别的键：不算连击，不扣
            run(f, src, ALL, 0.5);
        }
        run(f, src, ALL, 0.5);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertTrue(r.allHit());
    }

    @Test
    void unreachableNotesAreNotCounted() {
        IntPredicate noD = k -> k != D;
        FollowSession.Result r = playScale("tally-reach", false, noD, C, E, F);
        assertNotNull(r);
        assertEquals(3, r.notes(), "够不着的 D 不算");
        assertTrue(r.allHit());
    }

    @Test
    void nothingPlayedStillGivesAResultWithZeroHits() {
        FollowSession.Result r = playScale("tally-none", false, ALL);
        assertNotNull(r);
        assertEquals(4, r.notes());
        assertEquals(0, r.hit());
        assertFalse(r.allHit());
    }

    @Test
    void practiceRunsAreMarked() {
        Source src = hand("tally-practice", scale());
        FollowSession f = started(src, true, ALL);
        run(f, src, ALL, LEAD + 0.5);
        for (int k : new int[] {C, D, E, F}) {
            assertNull(f.takeResult(), "还没弹完");
            assertTrue(f.press(k));
            run(f, src, ALL, 0.6);
        }
        run(f, src, ALL, 1.0);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertTrue(r.practice());
        assertTrue(r.allHit());
    }

    @Test
    void seekingAwayLeavesTheSkippedNotesUnhit() {
        Source src = hand("tally-seek", scale());
        FollowSession f = started(src, false, ALL);
        run(f, src, ALL, LEAD);
        f.seek(0.5); // 跳到 1 秒：C、D 没弹
        run(f, src, ALL, 0.05);
        assertTrue(f.press(E));
        run(f, src, ALL, 0.45);
        assertTrue(f.press(F));
        run(f, src, ALL, 1.0);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertEquals(4, r.notes());
        assertEquals(2, r.hit());
        assertFalse(r.allHit());
    }

    @Test
    void playingAgainGivesANewResult() {
        Source src = hand("tally-again", scale());
        FollowSession f = started(src, false, ALL);
        run(f, src, ALL, LEAD + 2.5);
        assertNotNull(f.takeResult());
        assertNull(f.takeResult(), "取走了就没有了");
        assertFalse(f.isRunning());
        f.togglePlay(); // 再来一遍
        run(f, src, ALL, LEAD);
        for (int k : new int[] {C, D, E, F}) {
            assertTrue(f.press(k));
            run(f, src, ALL, 0.5);
        }
        run(f, src, ALL, 0.5);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertTrue(r.allHit());
    }

    @Test
    void aLoopingBoxSettlesEveryPass() {
        Score s = scale();
        FollowSession f = new FollowSession();
        String key = "tally-box";
        step(f, box(key, s, -0.5, 2.0), ALL);
        f.choosePart(0);
        double[] at = {0, 0.5, 1.0, 1.5};
        int[] order = {C, D, E, F};
        for (int i = 0; i < 4; i++) { // 第一遍全中
            step(f, box(key, s, at[i], 2.0), ALL);
            assertTrue(f.press(order[i]));
        }
        assertNull(f.takeResult(), "最后一个音的判定时间还没过");
        step(f, box(key, s, 1.9, 2.0), ALL);
        FollowSession.Result first = f.takeResult();
        assertNotNull(first);
        assertTrue(first.allHit());
        assertTrue(first.box());
        for (int i = 0; i < 4; i++) { // 第二遍只弹两个
            step(f, box(key, s, 2.0 + at[i], 2.0), ALL);
            if (i < 2) {
                assertTrue(f.press(order[i]));
            }
        }
        step(f, box(key, s, 3.9, 2.0), ALL);
        FollowSession.Result second = f.takeResult();
        assertNotNull(second);
        assertEquals(4, second.notes());
        assertEquals(2, second.hit());
    }

    @Test
    void aBoxPassThatEndsOnItsLastNoteIsSettledWhenTheNextPassStarts() {
        // 循环长度正好到最后一个音起音之后 0.1 秒：位置折回时这个音的判定时间还没过
        Score s = scale();
        FollowSession f = new FollowSession();
        String key = "tally-box-tight";
        step(f, box(key, s, -0.5, 1.6), ALL);
        f.choosePart(0);
        double[] at = {0, 0.5, 1.0, 1.5};
        int[] order = {C, D, E, F};
        for (int i = 0; i < 4; i++) {
            step(f, box(key, s, at[i], 1.6), ALL);
            assertTrue(f.press(order[i]));
        }
        step(f, box(key, s, 1.59, 1.6), ALL);
        assertNull(f.takeResult());
        step(f, box(key, s, 1.65, 1.6), ALL); // 第二遍
        FollowSession.Result r = f.takeResult();
        assertNotNull(r, "翻到下一遍时补上结算");
        assertTrue(r.allHit());
    }

    // ----------------------------------------------------------- 结算：十五键半路移过位置

    private static final IntPredicate LOW = k -> k == C || k == D;
    private static final IntPredicate HIGH = k -> k == E || k == F;

    @Test
    void notesMissedBeforeTheKeysWereMovedStillCount() {
        // 前两个音在键上、没弹；然后把十五键移走（前两个音够不着了），后两个音弹中：不能算全中
        Source src = hand("tally-moved-missed", scale());
        FollowSession f = started(src, false, LOW);
        run(f, src, LOW, LEAD);
        run(f, src, LOW, 0.9); // C、D 的判定时间都过了
        run(f, src, HIGH, 0.1);
        assertTrue(f.press(E));
        run(f, src, HIGH, 0.5);
        assertTrue(f.press(F));
        run(f, src, HIGH, 1.0);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertEquals(4, r.notes(), "过去的时候在键上的音，移走以后照样算");
        assertEquals(2, r.hit());
        assertFalse(r.allHit());
    }

    @Test
    void notesHitBeforeTheKeysWereMovedStillCount() {
        // 前两个音弹中了；然后把十五键移走，后两个音也弹中：四个都算，是全中
        Source src = hand("tally-moved-hit", scale());
        FollowSession f = started(src, false, LOW);
        run(f, src, LOW, LEAD);
        assertTrue(f.press(C));
        run(f, src, LOW, 0.5);
        assertTrue(f.press(D));
        run(f, src, LOW, 0.4);
        run(f, src, HIGH, 0.1);
        assertTrue(f.press(E));
        run(f, src, HIGH, 0.5);
        assertTrue(f.press(F));
        run(f, src, HIGH, 1.0);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertEquals(4, r.notes(), "弹中的音，移走以后照样算");
        assertEquals(4, r.hit());
        assertTrue(r.allHit());
    }

    @Test
    void aNoteOutOfReachWhenItPassedStaysUncounted() {
        // D 过去的时候不在键上；之后把键移回来、D 也够得着了：它还是不算
        IntPredicate noD = k -> k != D;
        Source src = hand("tally-moved-reach", scale());
        FollowSession f = started(src, false, noD);
        run(f, src, noD, LEAD);
        assertTrue(f.press(C));
        run(f, src, noD, 0.9);
        run(f, src, ALL, 0.1);
        assertTrue(f.press(E));
        run(f, src, ALL, 0.5);
        assertTrue(f.press(F));
        run(f, src, ALL, 1.0);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertEquals(3, r.notes());
        assertEquals(3, r.hit());
        assertTrue(r.allHit());
    }

    // ----------------------------------------------------------- 结算：音乐盒

    @Test
    void aMusicBoxIsNeverAPracticeRun() {
        // “练习模式”记着是开的也一样：音乐盒总是实时的，全中就是全中
        FollowSession remember = new FollowSession();
        remember.setPractice(true);
        try {
            Score s = scale();
            FollowSession f = new FollowSession();
            assertTrue(f.practice());
            String key = "tally-box-practice";
            step(f, box(key, s, -0.5, 0), ALL);
            f.choosePart(0);
            double[] at = {0, 0.5, 1.0, 1.5};
            int[] order = {C, D, E, F};
            for (int i = 0; i < 4; i++) {
                step(f, box(key, s, at[i], 0), ALL);
                assertTrue(f.press(order[i]));
            }
            step(f, box(key, s, 1.9, 0), ALL);
            FollowSession.Result r = f.takeResult();
            assertNotNull(r);
            assertTrue(r.allHit());
            assertTrue(r.box());
            assertFalse(r.practice());
        } finally {
            remember.setPractice(false);
        }
    }

    @Test
    void aBoxAtAnotherSpeedIsAnotherSourceButKeepsTheChosenPart() {
        // 决策 #65：同一首曲子换了速度，key 后面接上速度——提示要照新的速度重算，选好的声部不用重选
        Score two = score(part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62)),
                part(ChordEvent.of(0, Q, 90, 48), ChordEvent.of(Q, Q, 90, 50)));
        Score slow = io.github.ch3225.fifteenkey.core.play.Speed.apply(two, 60); // 原速 120
        String piece = "tempo-piece";
        String slowKey = FollowHost.keyAtTempo(piece, 60);
        assertEquals(piece, FollowHost.keyAtTempo(piece, 0));
        assertNotEquals(piece, slowKey);
        assertEquals(piece, FollowHost.pieceOf(slowKey));
        assertEquals(piece, FollowHost.pieceOf(piece));
        assertEquals("box:1234/5", FollowHost.pieceOf(FollowHost.keyAtTempo("box:1234/5", 132)));

        FollowSession first = new FollowSession();
        first.update(now, List.of(box(piece, two, 0.1, 0)), -1, ALL);
        assertEquals(-1, first.part(), "音乐盒默认不跟");
        first.choosePart(1);
        assertEquals(0.5, first.track().notes().stream().filter(n -> n.startTick() == Q).findFirst().orElseThrow().start(), 1e-9);

        // 停下、调慢、再放：下次打开界面看到的是另一个 key
        FollowSession again = new FollowSession();
        again.update(now, List.of(box(slowKey, slow, 0.1, 0)), -1, ALL);
        assertEquals(1, again.part(), "声部还是上次选的");
        assertEquals(1.0, again.track().notes().stream().filter(n -> n.startTick() == Q).findFirst().orElseThrow().start(), 1e-9,
                "提示照慢了一半的速度算");

        // 同一个界面开着时换速度也一样：是换了来源，时间重算，声部不变
        first.update(now, List.of(box(slowKey, slow, 0.1, 0)), -1, ALL);
        assertEquals(1, first.part());
        assertSame(slow, first.track().score());
        // 在慢的那边改选，原速那边下次也跟着
        first.choosePart(0);
        FollowSession back = new FollowSession();
        back.update(now, List.of(box(piece, two, 0.1, 0)), -1, ALL);
        assertEquals(0, back.part());
    }

    @Test
    void aSlowedBoxMarksItsResult() {
        // 音乐盒被调慢了（决策 #65）：结算里带着这个标记，照样不算练习
        Score s = scale();
        FollowSession f = new FollowSession();
        String key = "tally-box-slowed";
        double[] at = {0, 0.5, 1.0, 1.5};
        int[] order = {C, D, E, F};
        f.update(now, List.of(new Source(Kind.BOX, key, key, false, () -> s, false, -0.5, 0, true)), 0, ALL);
        f.choosePart(0);
        for (int i = 0; i < 4; i++) {
            f.update(now, List.of(new Source(Kind.BOX, key, key, false, () -> s, false, at[i], 0, true)), 0, ALL);
            assertTrue(f.press(order[i]));
        }
        f.update(now, List.of(new Source(Kind.BOX, key, key, false, () -> s, false, 1.9, 0, true)), 0, ALL);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertTrue(r.allHit());
        assertTrue(r.slowed());
        assertFalse(r.practice());
        // 原速的音乐盒、自己放的谱子都没有这个标记
        assertFalse(playScale("tally-not-slowed", false, ALL, C, D, E, F).slowed());
    }

    /** C D E 三个四分音符，最后是贴着小节末尾的一个十六分音符（1.875 秒起，2 秒结束，判定时间到 2.075 秒）。 */
    private static Score shortLastNote() {
        return score(part(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, 62), ChordEvent.of(2 * Q, Q, 90, 64),
                ChordEvent.of(3 * Q + 3 * Q / 4, Q / 4, 90, 65)));
    }

    @Test
    void aBoxThatEndsOnAShortLastNoteIsSettledWhenItStops() {
        // 不循环的音乐盒放完就不在了，最后一个音的判定时间还没过：在它消失时补上结算
        Score s = shortLastNote();
        FollowSession f = new FollowSession();
        String key = "tally-box-ends";
        step(f, box(key, s, -0.5, 0), ALL);
        f.choosePart(0);
        double[] at = {0, 0.5, 1.0, 1.875};
        int[] order = {C, D, E, F};
        for (int i = 0; i < 4; i++) {
            step(f, box(key, s, at[i], 0), ALL);
            assertTrue(f.press(order[i]));
        }
        step(f, box(key, s, 1.95, 0), ALL);
        assertNull(f.takeResult(), "最后一个音的判定时间还没过");
        f.update(now, List.of(), 0, ALL); // 放完了
        FollowSession.Result r = f.takeResult();
        assertNotNull(r, "音乐盒放完时补上结算");
        assertEquals(4, r.notes());
        assertTrue(r.allHit());
        assertTrue(r.box());
        f.update(now, List.of(), 0, ALL);
        assertNull(f.takeResult(), "只结算一次");
    }

    @Test
    void aBoxStoppedHalfwayGivesNoResult() {
        Score s = shortLastNote();
        FollowSession f = new FollowSession();
        String key = "tally-box-stopped";
        step(f, box(key, s, -0.5, 0), ALL);
        f.choosePart(0);
        step(f, box(key, s, 0, 0), ALL);
        assertTrue(f.press(C));
        step(f, box(key, s, 0.5, 0), ALL);
        assertTrue(f.press(D));
        step(f, box(key, s, 0.9, 0), ALL);
        f.update(now, List.of(), 0, ALL); // 半路停了，或者走出了范围
        assertNull(f.takeResult(), "没弹到最后一个音，不算弹完");
    }

    @Test
    void joiningABoxInALaterPassDoesNotSettleThePassesBefore() {
        // 界面打开时音乐盒已经放到第三遍：没看着的前两遍不结算；这一遍照常，错过的开头算漏弹
        Score s = scale();
        FollowSession f = new FollowSession();
        String key = "tally-box-late";
        step(f, box(key, s, 4.3, 2.0), ALL);
        f.choosePart(0);
        assertNull(f.takeResult(), "不替没看着的那一遍结算");
        step(f, box(key, s, 4.35, 2.0), ALL);
        assertNull(f.takeResult());
        step(f, box(key, s, 4.75, 2.0), ALL);
        step(f, box(key, s, 5.0, 2.0), ALL);
        assertTrue(f.press(E));
        step(f, box(key, s, 5.5, 2.0), ALL);
        assertTrue(f.press(F));
        step(f, box(key, s, 5.9, 2.0), ALL);
        FollowSession.Result r = f.takeResult();
        assertNotNull(r);
        assertEquals(4, r.notes());
        assertEquals(2, r.hit());
    }

    @Test
    void nearbyMusicBoxComesFirst() {
        Source hand = hand("follow-own", scale());
        FollowSession f = started(hand, false, ALL);
        run(f, hand, ALL, LEAD + 0.5);
        assertEquals(0.5, f.position(), 1e-6);

        Source near = box("follow-near", scale(), 1.0, 0);
        Source far = box("follow-far", scale(), 0.2, 0);
        List<Source> all = List.of(near, far, hand);
        f.update(now, all, 0, ALL);
        assertEquals("follow-near", f.source().key(), "音乐盒响了：改跟最近的音乐盒");
        assertFalse(f.isRunning());
        assertFalse(f.usable(hand));
        f.choose(hand);
        f.update(now, all, 0, ALL);
        assertEquals("follow-near", f.source().key(), "音乐盒在放时选不了总谱");
        f.choose(far);
        f.update(now, all, 0, ALL);
        assertEquals("follow-far", f.source().key(), "几首一起放时可以选");

        f.update(now, List.of(hand), 0, ALL);
        assertEquals("follow-own", f.source().key());
        assertFalse(f.isRunning());
        assertEquals(0.5, f.position(), 1e-6, "回到被打断的位置");
    }

    private static List<Integer> onsets(FollowSession f) {
        return f.takeOnsets().stream().map(FollowTrack.Note::key).toList();
    }

    @Test
    void everyOnsetIsReportedOnce() {
        Score s = scale();
        FollowSession f = new FollowSession();
        step(f, box("follow-onsets", s, -0.1, 2.0), ALL);
        assertEquals(List.of(), onsets(f), "还没开始");
        step(f, box("follow-onsets", s, 0.01, 2.0), ALL);
        assertEquals(List.of(C), onsets(f));
        step(f, box("follow-onsets", s, 0.52, 2.0), ALL);
        assertEquals(List.of(D), onsets(f), "不跟弹时也报");
        step(f, box("follow-onsets", s, 0.45, 2.0), ALL);
        assertEquals(List.of(), onsets(f));
        step(f, box("follow-onsets", s, 0.55, 2.0), ALL);
        assertEquals(List.of(), onsets(f), "时钟微调不重复报");
        step(f, box("follow-onsets", s, 1.45, 2.0), ALL);
        assertEquals(List.of(), onsets(f), "跳了进度：中间的 E 不补");
        step(f, box("follow-onsets", s, 1.49, 2.0), ALL);
        assertEquals(List.of(), onsets(f));
        step(f, box("follow-onsets", s, 1.51, 2.0), ALL);
        assertEquals(List.of(F), onsets(f));
        step(f, box("follow-onsets", s, 2.02, 2.0), ALL);
        assertEquals(List.of(C), onsets(f), "绕回开头");
    }

    private static final int[] KEYS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};

    /** 从 midi 起的一串四分音符，第 start 拍开始。 */
    private static ChordEvent[] tune(int start, int... midi) {
        ChordEvent[] out = new ChordEvent[midi.length];
        for (int i = 0; i < midi.length; i++) {
            out[i] = ChordEvent.of((start + i) * Q, Q, 90, midi[i]);
        }
        return out;
    }

    @Test
    void homeIsTheKeyAndOctaveOfTheScore() {
        // G 大调音阶 G4..G5；没写调号
        FollowTrack t = new FollowTrack(score(part(tune(0, 67, 69, 71, 72, 74, 76, 78, 79, 67, 71, 74, 79))));
        FollowTrack.Home h = t.home(0, 0, KEYS, 0, 71);
        assertEquals(7, h.tonic());
        assertEquals(7, Math.floorMod(h.position() + 21, 12));
        for (FollowTrack.Note n : t.notes()) {
            assertTrue(java.util.Arrays.binarySearch(KEYS, n.key() - h.position()) >= 0, "每个音都弹得到");
        }
        assertEquals(h, t.home(-1, 0, KEYS, 0, 71), "只听时按第一个有音的声部");
        // 音域太窄，G 放不下：调还是 G，位置取放得下的
        FollowTrack.Home narrow = t.home(0, 0, KEYS, 36, 37);
        assertEquals(7, narrow.tonic());
        assertTrue(narrow.position() == 36 || narrow.position() == 37);
    }

    @Test
    void homeFollowsModulation() {
        // 前 8 小节 C 大调，后 8 小节 A 大调
        int[] c = {60, 62, 64, 65, 67, 69, 71, 72, 72, 71, 69, 67, 65, 64, 62, 60};
        int[] a = {69, 71, 73, 74, 76, 78, 80, 81, 81, 80, 78, 76, 74, 73, 71, 69};
        List<ChordEvent> all = new ArrayList<>();
        all.addAll(List.of(tune(0, c)));
        all.addAll(List.of(tune(16, c)));
        all.addAll(List.of(tune(32, a)));
        all.addAll(List.of(tune(48, a)));
        FollowTrack t = new FollowTrack(score(part(all.toArray(new ChordEvent[0]))));
        assertEquals(0, t.home(0, 0, KEYS, 0, 71).tonic());
        assertEquals(9, t.home(0, 40 * Q, KEYS, 0, 71).tonic());
        assertEquals(32 * Q, t.home(0, 40 * Q, KEYS, 0, 71).fromTick(), "两段都干净时，分界就在小节线上");
    }

    /** C 大调 8 小节 + A 大调 8 小节，各由 16 个四分音符的音阶来回两遍组成；replace 里的拍子换成指定的音。 */
    private static FollowTrack twoKeys(int... replace) {
        int[] c = {60, 62, 64, 65, 67, 69, 71, 72, 72, 71, 69, 67, 65, 64, 62, 60};
        int[] a = {69, 71, 73, 74, 76, 78, 80, 81, 81, 80, 78, 76, 74, 73, 71, 69};
        int[] all = new int[64];
        for (int i = 0; i < 64; i++) {
            all[i] = (i < 32 ? c : a)[i % 16];
        }
        for (int i = 0; i < replace.length; i += 2) {
            all[replace[i]] = replace[i + 1];
        }
        return new FollowTrack(score(part(tune(0, all))));
    }

    private static void assertAllOnTheirOwnKeys(FollowTrack t) {
        for (FollowTrack.Note n : t.notes()) {
            FollowTrack.Home h = t.home(0, n.startTick(), KEYS, 0, 71);
            assertTrue(java.util.Arrays.binarySearch(KEYS, n.key() - h.position()) >= 0, "第 " + n.startTick() / Q + " 拍的音在自己那一段的键上");
        }
    }

    @Test
    void keyChangeWaitsForTheClosingNoteOfTheOldKey() {
        // 上一段的最后一个音（C5）落在转调后第一小节的第一拍，紧接着就是新调的升 C：C5 还算上一段，十五键等它过了再移
        FollowTrack t = twoKeys(32, 72, 33, 73);
        assertEquals(0, t.home(0, 32 * Q, KEYS, 0, 71).tonic(), "收尾的 C 还在 C 调里");
        FollowTrack.Home next = t.home(0, 33 * Q, KEYS, 0, 71);
        assertEquals(9, next.tonic());
        assertEquals(33 * Q, next.fromTick(), "分界在收尾音之后的第一个音上");
        assertAllOnTheirOwnKeys(t);
    }

    @Test
    void keyChangeStartsAtThePickupOfTheNewKey() {
        // 转调前一小节的最后一拍已经是新调的弱起（升 C）：从这个音起就算新调
        FollowTrack t = twoKeys(28, 65, 29, 67, 30, 72, 31, 73);
        assertEquals(0, t.home(0, 30 * Q, KEYS, 0, 71).tonic());
        FollowTrack.Home next = t.home(0, 31 * Q, KEYS, 0, 71);
        assertEquals(9, next.tonic(), "弱起已经按新调算");
        assertEquals(31 * Q, next.fromTick());
        assertAllOnTheirOwnKeys(t);
    }

    @Test
    void presetKeyChangesLeaveNoNoteBehindThatEitherSideCouldPlay() {
        // 土耳其进行曲右手：前一段收尾的 C5 落在 A 大调那段第一小节的第一拍（44640、167520 两处），要算在前一段里
        io.github.ch3225.fifteenkey.core.score.Score s = io.github.ch3225.fifteenkey.core.score.PresetScores.get("turkish_march");
        FollowTrack t = new FollowTrack(s);
        for (int tick : new int[] {44640, 167520}) {
            FollowTrack.Note c5 = t.notes().stream().filter(n -> n.part() == 0 && n.startTick() == tick).findFirst().orElseThrow();
            FollowTrack.Home h = t.home(0, tick, KEYS, 0, 63);
            assertEquals(0, h.tonic(), "tick " + tick);
            assertTrue(java.util.Arrays.binarySearch(KEYS, c5.key() - h.position()) >= 0, "tick " + tick + " 的音弹得到");
        }
    }
}
