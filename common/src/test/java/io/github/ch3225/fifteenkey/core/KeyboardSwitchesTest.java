package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 演奏界面的两个开关：“超出音域”和“跟随转调”（只有按钮，没有快捷键）。
 * 土耳其进行曲右手（声部 0，反复全写出来的版本）：C 调（位置 39）→ 第 45120 tick 起 A 调（位置 48）→ 123360 起 C → 168000 起 A。
 * 两次转 A 调的小节线在 44640、167520，但前一段收尾的 C5 正落在那一拍上，所以分界在它后面的第一个音。
 * 开关是 static，记到游戏结束，所以每个用例开头都先设成自己要的状态：前面的用例从“两个都关着”说起，
 * 刚进游戏时的状态（决策 #64：两个默认都开）在最后一组。
 */
class KeyboardSwitchesTest {
    private static final int SHIFT = 1;
    private static final int C4 = 39;
    private static final int IN_C = 39;
    private static final int IN_A = 48;
    private static final int TO_A = 45120;
    private static final int[] OFFSETS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    private static final int[] KEYS = {89, 85, 73, 79, 80, 72, 74, 75, 76, 59, 78, 77, 44, 46, 47};
    private static final Path LANG_DIR = TestPaths.langDir();

    /** 按顺序记下开始和停止的音。 */
    private static final class Log implements FifteenKeyboard.Sound {
        final List<String> events = new ArrayList<>();

        @Override
        public void play(int noteId, float volume) {
            events.add("on " + noteId);
        }

        @Override
        public void stop(int noteId) {
            events.add("off " + noteId);
        }
    }

    private record Drawn(String text, int x, int y, int argb) {
    }

    /** 记下文字的画布，字宽按 Minecraft 的字体估。 */
    private static final class Paper implements KeyboardCanvas {
        final Map<String, String> lang;
        final List<Drawn> texts = new ArrayList<>();

        Paper(String lang) {
            this.lang = lang(lang);
        }

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
        }

        @Override
        public void text(String text, int x, int y, int argb) {
            texts.add(new Drawn(text, x, y, argb));
        }

        @Override
        public int textWidth(String text) {
            return text.codePoints().map(c -> c >= 0x2E80 ? 9 : 6).sum();
        }

        @Override
        public String translate(String key) {
            return lang.getOrDefault(key, key);
        }

        @Override
        public void textureRotated(String path, float x, float y, float w, float h, float degrees, float alpha) {
        }

        @Override
        public void fillSmooth(float x1, float y1, float x2, float y2, int argb) {
        }

        @Override
        public void triangles(float[] xy, int[] argb, int vertices, boolean additive) {
        }

        @Override
        public float pixel() {
            return 1;
        }

        Drawn find(String text) {
            return texts.stream().filter(t -> t.text().equals(text)).findFirst().orElse(null);
        }
    }

    private static Map<String, String> lang(String name) {
        Map<String, String> out = new HashMap<>();
        try {
            Matcher m = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                    .matcher(Files.readString(LANG_DIR.resolve(name + ".json")));
            while (m.find()) {
                out.put(m.group(1), m.group(2));
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return out;
    }

    private final Log log = new Log();
    private long now = 1_000_000_000L;
    /** 放着的音乐盒（null = 没有）和它的位置；或者副手上的谱子。 */
    private Score box;
    private double seconds;
    private Score hand;
    private int width = 640;
    private int height = 360;

    /** 两个开关都关着时打开界面。 */
    private FifteenKeyboard keyboard(int minOctave, int maxOctave) {
        KeyboardMemory.switches(false, false);
        return open(minOctave, maxOctave);
    }

    /** 刚进游戏时打开界面：两个开关是默认状态，位置还没记过。 */
    private FifteenKeyboard atStart(int minOctave, int maxOctave) {
        KeyboardMemory.fresh();
        return open(minOctave, maxOctave);
    }

    private FifteenKeyboard open(int minOctave, int maxOctave) {
        FifteenKeyboard k = new FifteenKeyboard(log, minOctave, maxOctave);
        k.clock = () -> now;
        k.setFollowHost(new FollowHost() {
            @Override
            public List<Box> boxes() {
                return box == null ? List.of() : List.of(new Box("switches-box", "box", box, seconds, 0));
            }

            @Override
            public Hand hand() {
                return hand == null ? null : new Hand("switches-hand", "hand", hand, false);
            }

            @Override
            public int instrument() {
                return -1;
            }

            @Override
            public List<Played> playedByOthers() {
                return List.of();
            }
        });
        k.layout(width, height);
        k.keyPressed('F', SHIFT); // 回默认位置（这时界面还没读到谱子，不影响“跟随转调”）
        log.events.clear();
        return k;
    }

    private Paper frame(FifteenKeyboard k) {
        return frame(k, "zh_cn");
    }

    private Paper frame(FifteenKeyboard k, String lang) {
        now += 16_000_000L;
        Paper p = new Paper(lang);
        k.render(p, -1, -1);
        return p;
    }

    private void tap(FifteenKeyboard k, int key) {
        k.keyPressed(key, 0);
        k.keyReleased(key);
    }

    /** 跟着音乐盒里的土耳其进行曲右手弹，现在在 tick 处。 */
    private FifteenKeyboard following(double tick) {
        box = PresetScores.get("turkish_march");
        FifteenKeyboard k = keyboard(0, 7);
        at(k, tick);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        frame(k);
        return k;
    }

    private void at(FifteenKeyboard k, double tick) {
        seconds = box.tempo().secondsAt((int) tick);
        frame(k);
    }

    private FollowTrack.Note noteAt(int tick) {
        return new FollowTrack(PresetScores.get("turkish_march")).notes().stream()
                .filter(n -> n.part() == 0 && n.startTick() == tick).findFirst().orElseThrow();
    }

    // =========================================================== 超出音域

    @Test
    void limitsWithoutAndWithBeyond() {
        FifteenKeyboard k = keyboard(3, 5); // 音域 36 ~ 71
        push(k, 'W', 80);
        assertEquals(47, k.position());
        push(k, 'S', 80);
        assertEquals(36, k.position());
        assertTrue(k.toggleBeyond());
        push(k, 'S', 80);
        assertEquals(12, k.position(), "最高的键还在音域内");
        push(k, 'W', 80);
        assertEquals(71, k.position(), "第一个键还在音域内，也不移出琴键条");
        k.toggleBeyond();
        FifteenKeyboard low = keyboard(0, 2); // 音域 0 ~ 35
        low.toggleBeyond();
        push(low, 'S', 80);
        assertEquals(0, low.position(), "琴键条左边没有更低的键");
        push(low, 'W', 80);
        assertEquals(35, low.position());
        low.toggleBeyond();
    }

    private static void push(FifteenKeyboard k, int key, int times) {
        for (int i = 0; i < times; i++) {
            k.keyPressed(key, 0);
        }
    }

    @Test
    void octaveKeysReachBeyondToo() {
        FifteenKeyboard k = keyboard(3, 5);
        k.keyPressed('D', 0);
        assertEquals(C4, k.position());
        k.toggleBeyond();
        k.keyPressed('D', 0);
        k.keyPressed('D', 0);
        assertEquals(C4 + 24, k.position());
        k.keyPressed('D', 0);
        assertEquals(C4 + 24, k.position());
        k.toggleBeyond();
    }

    @Test
    void keysOutOfRangeAreSilentAndDimmed() {
        FifteenKeyboard k = keyboard(3, 5);
        assertEquals(KeyboardTheme.COLOR_KEY_HINT, frame(k).find("/").argb());
        k.toggleBeyond();
        k.keyPressed('D', 0); // 51：第 13 个键（72）起够不着
        tap(k, KEYS[14]);
        assertEquals(List.of(), log.events);
        tap(k, KEYS[11]);
        assertEquals(List.of("on 70", "off 70"), log.events);
        Paper p = frame(k);
        assertEquals(KeyboardTheme.COLOR_DISABLED, p.find("/").argb());
        assertEquals(KeyboardTheme.COLOR_KEY_HINT, p.find("Y").argb());
        k.toggleBeyond();
    }

    @Test
    void turningBeyondOffPutsTheKeysBackInTheSameKey() {
        FifteenKeyboard k = keyboard(3, 5);
        k.toggleBeyond();
        push(k, 'D', 2);
        assertEquals(C4 + 24, k.position());
        k.toggleBeyond();
        assertFalse(k.isBeyond());
        assertEquals(C4, k.position());
    }

    @Test
    void beyondIsRememberedTogetherWithThePosition() {
        FifteenKeyboard k = keyboard(3, 5);
        k.toggleBeyond();
        k.keyPressed('D', 0);
        FifteenKeyboard again = new FifteenKeyboard(log, 3, 5);
        assertTrue(again.isBeyond());
        assertEquals(C4 + 12, again.position());
        again.toggleBeyond();
    }

    /** 120 bpm：C4、F6（乐器发不出）、D4 三个四分音符。 */
    private static Score withHighNote() {
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                        ChordEvent.of(0, 480, 90, 72), ChordEvent.of(480, 480, 90, 96), ChordEvent.of(960, 480, 90, 74)))))));
    }

    @Test
    void practiceDoesNotWaitForNotesOutOfRange() {
        hand = withHighNote();
        FifteenKeyboard k = keyboard(3, 5); // 最高 71；96 − 21 = 75
        frame(k);
        k.toggleBeyond();
        k.keyPressed('D', 0);
        assertEquals(51, k.position());
        FollowTrack.Note high = new FollowTrack(hand).notes().get(1);
        assertEquals(14, k.slotOf(high), "提示还在，只是暗");
        practice(k);
        play(k, 5); // 前面空两小节（4 秒）
        assertEquals(0, k.session.position(), 1e-6, "等第一个音");
        tap(k, KEYS[0]);
        play(k, 2);
        assertEquals(1.0, k.session.position(), 1e-6, "越过发不出的音，等第三个");
        k.keyPressed('T', 0);
        k.toggleBeyond();
    }

    private void practice(FifteenKeyboard k) {
        if (!k.session.practice()) {
            k.keyPressed('T', 0);
        }
        k.keyPressed(' ', 0);
    }

    private void play(FifteenKeyboard k, double sec) {
        for (int i = 0; i < sec * 1000 / 16; i++) {
            frame(k);
        }
    }

    @Test
    void theSwitchesHaveNoShortcutKeys() {
        // G 挨着 H、B 挨着 N，都是音键：演奏时碰到不能把开关拨了
        FifteenKeyboard k = following(20000);
        boolean tracking = k.isTracking();
        boolean beyond = k.isBeyond();
        int at = k.position();
        assertFalse(k.keyPressed('G', 0));
        assertFalse(k.keyPressed('B', 0));
        assertEquals(tracking, k.isTracking());
        assertEquals(beyond, k.isBeyond());
        assertEquals(at, k.position());
    }

    // =========================================================== 跟随转调

    @Test
    void keysMoveExactlyAtTheKeyChange() {
        FifteenKeyboard k = following(20000);
        k.keyPressed('W', 0);
        assertTrue(k.toggleTracking());
        assertEquals(IN_C, k.position(), "一打开就到位");
        at(k, TO_A - 2);
        assertEquals(IN_C, k.position());
        at(k, TO_A);
        assertEquals(IN_A, k.position());
        at(k, 123360 - 2);
        assertEquals(IN_A, k.position());
        at(k, 123360);
        assertEquals(IN_C, k.position());
        at(k, 167520);
        assertEquals(IN_C, k.position(), "C 段收尾的那个 C5 还按 C 调弹，等它过了再移");
        at(k, 168000);
        assertEquals(IN_A, k.position());
        assertTrue(k.isTracking());
        k.keyPressed('F', 0);
        assertTrue(k.isTracking(), "按“定位”没有影响");
    }

    @Test
    void withoutTheSwitchTheKeysStayAndPromptsUseThePosition() {
        FifteenKeyboard k = following(20000);
        assertFalse(k.isTracking());
        for (int tick : new int[]{20000, TO_A, 123360}) {
            at(k, tick);
            assertEquals(IN_C, k.position());
            for (FollowTrack.Note n : new FollowTrack(box).notes()) {
                int slot = java.util.Arrays.binarySearch(OFFSETS, n.key() - IN_C);
                assertEquals(Math.max(-1, slot), k.slotOf(n));
            }
        }
    }

    @Test
    void promptsAfterTheKeyChangeAlreadyUseTheNewPosition() {
        FifteenKeyboard k = following(20000);
        k.toggleTracking();
        FollowTrack track = new FollowTrack(box);
        List<Integer> before = track.notes().stream().map(k::slotOf).toList();
        FollowTrack.Note first = noteAt(TO_A);
        assertEquals(Math.max(-1, java.util.Arrays.binarySearch(OFFSETS, first.key() - IN_A)), k.slotOf(first));
        long moved = track.notes().stream().filter(n -> n.part() == 0 && n.startTick() >= TO_A && n.startTick() < 123360
                && k.slotOf(n) >= 0 && k.slotOf(n) != java.util.Arrays.binarySearch(OFFSETS, n.key() - IN_C)).count();
        assertTrue(moved > 50, "转调后的音确实换了键：" + moved);
        for (int tick : new int[]{44640, TO_A - 1, TO_A, 123360, 167520, 168000}) {
            at(k, tick);
            assertEquals(before, track.notes().stream().map(k::slotOf).toList(), "移位时提示一个都不跳");
        }
    }

    /** 跟着 {@link #cThenA} 弹，打开跟随转调。 */
    private FifteenKeyboard followingShort() {
        box = cThenA();
        FifteenKeyboard k = keyboard(0, 7);
        at(k, 0);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        k.toggleTracking();
        return k;
    }

    @Test
    void aLateHitSoundsItsOwnPitchAfterTheMove() {
        FifteenKeyboard k = followingShort();
        FollowTrack.Note n = new FollowTrack(box).notes().get(32);
        at(k, 7560);
        int before = k.position();
        at(k, 7680 + 20);
        assertNotEquals(before, k.position());
        int slot = k.slotOf(n);
        assertEquals(before + OFFSETS[slot], n.key());
        int now = k.position() + OFFSETS[slot];
        assertNotEquals(n.key(), now);
        tap(k, KEYS[slot]);
        assertEquals(List.of("on " + n.key(), "off " + n.key()), log.events);
        tap(k, KEYS[slot]);
        assertEquals("on " + now, log.events.get(2), "没有提示时照现在的位置响");
    }

    /** 四小节 C 大调，接着四小节 A 大调（第 7680 tick 起，第一个音是 #C5）。 */
    private static Score cThenA() {
        List<io.github.ch3225.fifteenkey.core.score.Event> events = new ArrayList<>();
        int[] c = {60, 62, 64, 65, 67, 69, 71, 72};
        int[] a = {73, 71, 69, 68, 66, 68, 69, 73};
        for (int i = 0; i < 64; i++) {
            int len = i == 31 ? 120 : 240; // 转调前最后半拍分成两个音，最后一个离转调够近，晚按时还在判定窗口里
            events.add(ChordEvent.of(i * 240, len, 90, i < 32 ? c[i % 8] : a[i % 8]));
            if (i == 31) {
                events.add(ChordEvent.of(i * 240 + 120, 120, 90, 65));
            }
        }
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(9700), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, events)))));
    }

    @Test
    void anEarlyHitSoundsItsOwnPitchAndKeepsSoundingThroughTheMove() {
        FifteenKeyboard k = followingShort();
        at(k, 7680 - 80);
        int before = k.position();
        FollowTrack.Note n = new FollowTrack(box).notes().get(33);
        int slot = k.slotOf(n);
        assertNotEquals(n.key(), before + OFFSETS[slot]);
        int other = (slot + 1) % 15;
        k.keyPressed(KEYS[other], 0); // 没对上提示的键，按着不放
        k.keyPressed(KEYS[slot], 0);
        assertEquals(List.of("on " + (before + OFFSETS[other]), "on " + n.key()), log.events);
        at(k, 7680);
        assertNotEquals(before, k.position());
        assertEquals(List.of("off " + (before + OFFSETS[other])), log.events.subList(2, log.events.size()), "别的键断开，早按的这个接着响");
        k.keyPressed(KEYS[other], 0); // 键盘连发
        k.keyPressed(KEYS[slot], 0);
        assertEquals(3, log.events.size(), "松手之前不会自己再响");
        k.keyReleased(KEYS[slot]);
        k.keyReleased(KEYS[other]);
        assertEquals("off " + n.key(), log.events.get(3));
        tap(k, KEYS[other]);
        assertEquals("on " + (k.position() + OFFSETS[other]), log.events.get(4));
    }

    @Test
    void practiceWaitsOnTheFirstNoteAfterTheChangeWithTheKeysMoved() {
        hand = cThenA();
        FifteenKeyboard k = keyboard(0, 7);
        frame(k);
        k.toggleTracking();
        practice(k);
        List<FollowTrack.Note> notes = new FollowTrack(hand).notes();
        int from = k.position();
        frame(k);
        for (int i = 0; i < 34; i++) {
            for (int f = 0; f < 400 && Math.abs(k.session.position() - notes.get(i).start()) > 1e-9; f++) {
                frame(k);
            }
            frame(k);
            assertEquals(notes.get(i).start(), k.session.position(), 1e-6, "停在第 " + i + " 个音");
            if (i == 32) {
                assertEquals(from, k.position());
            }
            if (i == 33) {
                assertNotEquals(from, k.position());
            }
            tap(k, KEYS[k.slotOf(notes.get(i))]);
        }
        k.keyPressed('T', 0);
    }

    @Test
    void movingByHandTurnsFollowingOff() {
        for (int key : new int[]{'A', 'D', '[', ']', 'W', 'S'}) {
            FifteenKeyboard k = following(20000);
            k.toggleTracking();
            assertTrue(k.isTracking());
            k.keyPressed(key, 0);
            assertFalse(k.isTracking(), "" + (char) key);
        }
        FifteenKeyboard k = following(20000);
        k.toggleTracking();
        k.keyPressed('F', SHIFT);
        assertFalse(k.isTracking(), "Shift+F");
        k.toggleTracking();
        k.mouseClicked(width - 40, height - 25); // 琴键条最右边
        k.mouseReleased();
        assertFalse(k.isTracking(), "琴键条");
        k.toggleTracking();
        Drawn name = frame(k).texts.stream().filter(t -> t.text().equals("C") && t.x() < 100).findFirst().orElseThrow();
        k.mouseClicked(name.x() + 33, name.y() + 4); // 表盘三点钟方向
        k.mouseReleased();
        assertNotEquals(IN_C, k.position());
        assertFalse(k.isTracking(), "表盘");
    }

    @Test
    void followingNeedsAScore() {
        FifteenKeyboard k = keyboard(0, 7);
        assertFalse(k.toggleTracking());
        assertFalse(k.isTracking());
        assertNull(frame(k).find("跟随转调：关"));
    }

    // =========================================================== 刚进游戏时（决策 #64：两个开关默认都开）

    @Test
    void bothSwitchesAreOnWhenTheGameStarts() {
        assertTrue(FifteenKeyboard.BEYOND_AT_START);
        assertTrue(FifteenKeyboard.TRACKING_AT_START);
        FifteenKeyboard k = atStart(3, 5); // 音域 36 ~ 71
        assertTrue(k.isBeyond());
        assertTrue(k.isTracking());
        assertEquals(C4, k.position(), "打开时还是在音域里的默认位置");
        push(k, 'S', 80);
        assertEquals(12, k.position(), "不用点按钮就能移到音域外面");
    }

    @Test
    void theKeysFollowTheScoreWithoutPressingTheButton() {
        box = PresetScores.get("turkish_march");
        FifteenKeyboard k = atStart(0, 7);
        at(k, 20000);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        frame(k);
        assertEquals(IN_C, k.position());
        at(k, TO_A - 2);
        assertEquals(IN_C, k.position());
        at(k, TO_A);
        assertEquals(IN_A, k.position(), "没点过“跟随转调”，转调时也自己移过去");
        assertTrue(k.isTracking());
        assertEquals(KeyboardTheme.COLOR_PIANO_SPAN, frame(k).find("跟随转调：开").argb());
    }

    @Test
    void theSuggestedPlaceReachesBeyondTheRangeRatherThanDroppingAnOctave() {
        // 决策 #70。里拉琴（八度 1 ~ 5，发得出 12 ~ 71）：A4 那个位置只有最上面的 A6 一个键出了音域
        box = PresetScores.get("turkish_march");
        FifteenKeyboard k = atStart(1, 5);
        at(k, 20000);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        frame(k);
        assertEquals(IN_C, k.position());
        at(k, TO_A);
        assertEquals(IN_A, k.position(), "转到 A 大调时放在 A4，不因为差一个键掉到 A3");
        assertTrue(k.isTracking());
        k.toggleBeyond(); // 关掉“超出音域”：只能在音域里面
        frame(k);
        assertEquals(IN_A - 12, k.position());
        assertTrue(k.isTracking(), "关这个开关不算玩家自己挪位置");
        k.toggleBeyond();
        frame(k);
        assertEquals(IN_A, k.position(), "再打开，又回到 A4");
    }

    @Test
    void movingTheKeysWithoutAScoreLeavesFollowingOn() {
        FifteenKeyboard k = atStart(0, 7);
        frame(k);
        k.keyPressed('D', 0);
        k.keyPressed('W', 0);
        assertEquals(C4 + 13, k.position());
        k.keyPressed('F', SHIFT);
        assertEquals(C4, k.position());
        assertTrue(k.isTracking(), "没有谱子时挪位置，不动这个开关");
        box = PresetScores.get("turkish_march"); // 之后身边的音乐盒放起来了
        at(k, 20000);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        at(k, TO_A);
        assertEquals(IN_A, k.position(), "照样跟着转调");
    }

    @Test
    void movingTheKeysWhileFollowingAScoreStillTurnsFollowingOff() {
        box = PresetScores.get("turkish_march");
        FifteenKeyboard k = atStart(0, 7);
        at(k, 20000);
        while (k.session.part() != 0) {
            k.keyPressed('X', 0);
        }
        frame(k);
        assertTrue(k.isTracking());
        k.keyPressed('D', 0); // 自己挪了位置
        assertFalse(k.isTracking());
        at(k, TO_A);
        assertEquals(IN_C + 12, k.position(), "不再跟着谱子移");
    }

    // =========================================================== 按钮

    @Test
    void buttonsShowTheirStateAndToggle() {
        FifteenKeyboard k = following(20000);
        Drawn follow = frame(k).find("跟随转调：关");
        Drawn beyond = frame(k).find("超出音域：关");
        k.mouseClicked(follow.x() + 5, follow.y() + 3);
        k.mouseClicked(beyond.x() + 5, beyond.y() + 3);
        assertTrue(k.isTracking());
        assertTrue(k.isBeyond());
        Paper p = frame(k);
        assertEquals(KeyboardTheme.COLOR_PIANO_SPAN, p.find("跟随转调：开").argb());
        assertEquals(KeyboardTheme.COLOR_PIANO_SPAN, p.find("超出音域：开").argb());
        assertEquals(p.lang.get("fifteen_key_ensemble.follow.track_key.tooltip"), k.hoverTooltip(p, follow.x() + 5, follow.y() + 3));
        assertEquals(p.lang.get("fifteen_key_ensemble.beyond.tooltip"), k.hoverTooltip(p, beyond.x() + 5, beyond.y() + 3));
        k.toggleTracking();
        k.toggleBeyond();
        assertFalse(k.isTracking());
        assertFalse(k.isBeyond());
    }

    @Test
    void buttonsNeverCoverAnythingElse() {
        for (String lang : new String[]{"zh_cn", "en_us", "ja_jp"}) {
            for (width = 320; width <= 1000; width += 17) {
                for (height = 240; height <= 560; height += 13) {
                    FifteenKeyboard k = following(20000);
                    frame(k, lang);
                    checkBeyondButton(k, lang + " " + width + "x" + height);
                    checkFollowButton(k, lang + " " + width + "x" + height);
                }
            }
        }
    }

    private static int read(Object from, String field) {
        try {
            Field f = from.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.getInt(from);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void checkBeyondButton(FifteenKeyboard k, String at) {
        int x = read(k, "beyondX");
        int y = read(k, "beyondY");
        int right = x + read(k, "beyondW");
        int bottom = y + read(k, "beyondH");
        int gridTop = read(k, "gridY");
        int button = read(k, "button");
        int gridBottom = gridTop + 3 * button + 2 * read(k, "spacing");
        assertTrue(x >= 0 && y >= 6 + FollowBar.HEIGHT, at + "：不出窗口、不碰最上面一行");
        assertTrue(right <= read(k, "left") || y >= gridBottom, at + "：不盖住音键");
        int dial = read(k, "dial");
        assertTrue(bottom <= read(k, "fallTop") || right < read(k, "dialX") + dial + 8, at + "：不盖住瀑布流");
        double r = dial / 2.0;
        double dx = Math.max(0, read(k, "dialX") + r - right);
        double dy = Math.max(0, read(k, "dialY") + r - bottom);
        assertTrue(Math.hypot(dx, dy) >= r - 0.5, at + "：不盖住表盘");
    }

    private void checkFollowButton(FifteenKeyboard k, String at) {
        FollowBar bar;
        try {
            Field f = FifteenKeyboard.class.getDeclaredField("bar");
            f.setAccessible(true);
            bar = (FollowBar) f.get(k);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        assertTrue(read(bar, "trackW") > 0, at);
        assertTrue(read(bar, "trackX") + read(bar, "trackW") <= width - 64 - 6 - 8, at + "：不碰“普通模式”按钮");
    }

    @Test
    void languageFilesHaveTheSameKeys() {
        TreeSet<String> zh = new TreeSet<>(lang("zh_cn").keySet());
        assertEquals(zh, new TreeSet<>(lang("en_us").keySet()));
        assertEquals(zh, new TreeSet<>(lang("ja_jp").keySet()));
        for (String key : List.of("follow.track_key.on", "follow.track_key.off", "follow.track_key.tooltip", "beyond.on", "beyond.off", "beyond.tooltip")) {
            assertTrue(zh.contains("fifteen_key_ensemble." + key), key);
        }
    }
}
