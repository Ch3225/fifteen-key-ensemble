package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Kind;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Source;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 瀑布流里三种音的颜色（决策 #67）：自己这个声部在十五键上的音是按钮的颜色；自己这个声部里十五键弹不到的音是白色、接近不透明；
 * 别的乐器的音是很透的灰色。后两种以前是同一种灰白色，只差深浅，混在一起分不出来。
 */
class WaterfallColoursTest {
    private static final int Q = 480;
    private static final int[] OFFSETS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    /** 琴键条上的键号（0 = A0）：C4 在十五键上，F♯4 是半音弹不到，G2 给另一个声部。 */
    private static final int C4 = 39;
    private static final int F_SHARP_4 = 45;
    private static final int G2 = 22;
    private static final int MIDI = 21;
    private static final double TOP = 100;
    private static final double BOTTOM = 200;

    private record Vertex(float x, float y, int argb) {
        int rgb() {
            return argb & 0xFFFFFF;
        }

        int alpha() {
            return argb >>> 24;
        }
    }

    /** 只记三角形的画布。 */
    private static final class Paper implements KeyboardCanvas {
        final List<Vertex> vertices = new ArrayList<>();

        @Override
        public void triangles(float[] xy, int[] argb, int n, boolean additive) {
            for (int i = 0; i < n; i++) {
                vertices.add(new Vertex(xy[2 * i], xy[2 * i + 1], argb[i]));
            }
        }

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
        }

        @Override
        public void text(String text, int x, int y, int argb) {
        }

        @Override
        public int textWidth(String text) {
            return 0;
        }

        @Override
        public String translate(String key) {
            return key;
        }

        @Override
        public void textureRotated(String path, float x, float y, float w, float h, float degrees, float alpha) {
        }

        @Override
        public void fillSmooth(float x1, float y1, float x2, float y2, int argb) {
        }

        @Override
        public float pixel() {
            return 1;
        }
    }

    /** 声部 0：第二拍 C4，第三拍 F♯4；声部 1：第二拍起一个二分音符 G2。 */
    private static Score score() {
        Part mine = new Part("mine", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                ChordEvent.of(Q, Q, 90, C4 + MIDI), ChordEvent.of(2 * Q, Q, 90, F_SHARP_4 + MIDI)))));
        Part other = new Part("other", 1, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(
                ChordEvent.of(Q, 2 * Q, 90, G2 + MIDI)))));
        return new Score(new ScoreMeta("waterfall", "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(mine, other));
    }

    private final PianoStrip piano = strip();

    private static PianoStrip strip() {
        PianoStrip p = new PianoStrip(OFFSETS);
        p.layout(10, 200, 30, 9);
        return p;
    }

    /** 音乐盒放到 seconds 秒时，跟着第 part 个声部（-1 = 没选）画出来的瀑布流。 */
    private List<Vertex> draw(int part, double seconds, double show) {
        Score s = score();
        FollowSession f = new FollowSession();
        String key = "waterfall-" + part + "-" + seconds;
        f.update(1_000_000_000L, List.of(new Source(Kind.BOX, key, key, false, () -> s, false, seconds, 0)), -1, k -> true);
        if (part >= 0) {
            f.choosePart(part);
        }
        assertEquals(part, f.part());
        Mesh mesh = new Mesh();
        FollowPainter.waterfall(mesh, f, piano, n -> n.key() == C4 ? 0 : -1, k -> true, show, TOP, BOTTOM, 1);
        Paper paper = new Paper();
        mesh.flush(paper, false);
        return paper.vertices;
    }

    /** 落在某个琴键上方的那些顶点（背景和小节线横跨整条琴键，不算）。 */
    private List<Vertex> over(List<Vertex> all, int key) {
        List<Vertex> out = new ArrayList<>();
        for (Vertex v : all) {
            boolean fullWidth = v.x() == piano.left() || v.x() == piano.right();
            if (!fullWidth && v.x() >= piano.keyLeft(key) - 1.5 && v.x() <= piano.keyRight(key) + 1.5) {
                out.add(v);
            }
        }
        return out;
    }

    private static int strongest(List<Vertex> vs) {
        return vs.stream().mapToInt(Vertex::alpha).max().orElse(0);
    }

    @Test
    void theThreeKeysDoNotOverlapOnTheStrip() {
        assertTrue(piano.keyRight(G2) + 3 < piano.keyLeft(C4));
        assertTrue(piano.keyRight(C4) + 3 < piano.keyLeft(F_SHARP_4));
    }

    @Test
    void notesOnTheFifteenKeysUseTheButtonColour() {
        List<Vertex> c4 = over(draw(0, 0.1, 1), C4);
        assertFalse(c4.isEmpty());
        int button = KeyboardTheme.NOTE_ARGB[0] & 0xFFFFFF;
        assertTrue(c4.stream().anyMatch(v -> v.rgb() == button));
        assertTrue(c4.stream().allMatch(v -> v.rgb() == button || v.rgb() == 0xFFFFFF), "按钮的颜色，加一条白色的前沿");
        assertNotEquals(0xFFFFFF, button);
    }

    @Test
    void notesOfMyPartThatTheFifteenKeysCannotPlayAreWhiteAndNearlyOpaque() {
        List<Vertex> sharp = over(draw(0, 0.1, 1), F_SHARP_4);
        assertFalse(sharp.isEmpty());
        assertTrue(sharp.stream().allMatch(v -> v.rgb() == 0xFFFFFF));
        // 正在响的时候看得最清楚：琴键上沿那一条就是它的不透明度
        List<Vertex> sounding = over(draw(0, 1.2, 1), F_SHARP_4);
        int alpha = strongest(sounding);
        assertTrue(alpha >= 200, "接近不透明，实际 " + alpha);
        assertTrue(alpha < 255, "但不是完全不透明");
    }

    @Test
    void aNoteTheKeysCannotPlayStaysWhiteAfterItsMomentHasPassed() {
        // F♯4 从第 1 秒响到 1.5 秒；判定时间（0.2 秒）过了以后，弹得到的音会暗下去，弹不到的音不变
        List<Vertex> late = over(draw(0, 1.3, 1), F_SHARP_4);
        assertFalse(late.isEmpty());
        assertTrue(late.stream().allMatch(v -> v.rgb() == 0xFFFFFF));
        assertTrue(strongest(late) >= 200, "实际 " + strongest(late));
        // 对照：C4 从 0.5 秒响到 1 秒，没按，过了判定时间只剩三成
        List<Vertex> missed = over(draw(0, 0.8, 1), C4);
        assertFalse(missed.isEmpty());
        assertTrue(strongest(missed) <= 80, "实际 " + strongest(missed));
    }

    @Test
    void otherInstrumentsAreAVeryFaintGreyShadow() {
        for (double seconds : new double[]{0.1, 0.7, 1.2}) { // 还没落到、正在响
            List<Vertex> other = over(draw(0, seconds, 1), G2);
            assertFalse(other.isEmpty(), "别的乐器还画着");
            assertTrue(other.stream().allMatch(v -> v.rgb() == FollowPainter.OTHER_PART_RGB), "只有灰色，没有白边，也不发光");
            assertTrue(strongest(other) <= 31, "很透，实际 " + strongest(other));
            assertTrue(strongest(other) >= 8, "但看得见");
        }
        assertNotEquals(0xFFFFFF, FollowPainter.OTHER_PART_RGB);
    }

    @Test
    void theTwoKindsCannotBeMistakenForEachOther() {
        List<Vertex> all = draw(0, 1.2, 1);
        int white = strongest(over(all, F_SHARP_4));
        int grey = strongest(over(all, G2));
        assertTrue(white >= 6 * grey, "白 " + white + "，灰 " + grey);
        // 颜色本身也不一样：灰色明显比白色暗
        int g = FollowPainter.OTHER_PART_RGB;
        int brightness = ((g >> 16 & 0xFF) + (g >> 8 & 0xFF) + (g & 0xFF)) / 3;
        assertTrue(brightness < 180, "灰色的亮度 " + brightness);
        assertTrue(brightness > 90);
    }

    @Test
    void followingTheOtherPartSwapsTheRoles() {
        List<Vertex> all = draw(1, 1.2, 1);
        // 现在 G2 是自己的，十五键上没有它：白色；原来的两个音成了别的乐器
        assertTrue(over(all, G2).stream().allMatch(v -> v.rgb() == 0xFFFFFF));
        assertTrue(strongest(over(all, G2)) >= 200);
        assertTrue(over(all, F_SHARP_4).stream().allMatch(v -> v.rgb() == FollowPainter.OTHER_PART_RGB));
        assertFalse(over(draw(1, 0.1, 1), C4).isEmpty());
        assertTrue(over(draw(1, 0.1, 1), C4).stream().allMatch(v -> v.rgb() == FollowPainter.OTHER_PART_RGB));
    }

    @Test
    void withoutAPartEveryInstrumentIsShownAlike() {
        List<Vertex> all = draw(-1, 1.2, 1);
        assertTrue(strongest(over(all, G2)) >= 200);
        assertTrue(strongest(over(all, F_SHARP_4)) >= 200);
        assertTrue(over(all, G2).stream().noneMatch(v -> v.rgb() == FollowPainter.OTHER_PART_RGB));
    }

    @Test
    void nothingFallsWhileNotPlaying() {
        List<Vertex> all = draw(0, 0.1, 0);
        assertTrue(over(all, C4).isEmpty());
        assertTrue(over(all, F_SHARP_4).isEmpty());
        assertTrue(over(all, G2).isEmpty());
    }
}
