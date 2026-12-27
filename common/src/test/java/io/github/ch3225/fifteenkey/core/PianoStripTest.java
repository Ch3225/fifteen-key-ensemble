package io.github.ch3225.fifteenkey.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 琴键条上谱子建议位置的灰框（决策 #44）：什么时候画、画在哪、里面的白键什么颜色。 */
class PianoStripTest {
    private static final int[] OFFSETS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    private static final long FRAME = 16_000_000L;
    private static final int TOP = 20;
    private static final int HEIGHT = 40;
    private static final int GHOST_RGB = KeyboardTheme.COLOR_PIANO_GHOST & 0xFFFFFF;

    private record Rect(float x1, float y1, float x2, float y2, int argb) {
    }

    /** 只记下画了哪些矩形的画布。 */
    private static final class Recorder implements KeyboardCanvas {
        final List<Rect> rects = new ArrayList<>();

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
            rects.add(new Rect(x1, y1, x2, y2, argb));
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
            rects.add(new Rect(x1, y1, x2, y2, argb));
        }

        @Override
        public void triangles(float[] xy, int[] argb, int vertices, boolean additive) {
        }

        @Override
        public float pixel() {
            return 1;
        }

        /** 灰框的四条边。 */
        List<Rect> ghost() {
            return rects.stream().filter(r -> (r.argb() & 0xFFFFFF) == GHOST_RGB).toList();
        }

        /** 第 note 个琴键（白键）画成了什么颜色。 */
        int whiteKey(PianoStrip strip, int note) {
            for (Rect r : rects) {
                if (r.x1() == strip.keyLeft(note) && r.y1() == TOP && r.y2() == TOP + HEIGHT) {
                    return r.argb();
                }
            }
            throw new AssertionError("key " + note + " was not drawn");
        }
    }

    private long now = 1_000_000_000L;

    /** 画半秒多（淡入淡出早就走完），返回最后一帧画了什么。 */
    private Recorder settle(PianoStrip strip, int first, int ghost) {
        Recorder last = new Recorder();
        for (int frame = 0; frame < 40; frame++) {
            last = new Recorder();
            strip.render(last, now, first, ghost, new boolean[OFFSETS.length], 0, PianoStrip.KEY_COUNT - 1, false);
            now += FRAME;
        }
        return last;
    }

    private static PianoStrip strip() {
        PianoStrip strip = new PianoStrip(OFFSETS);
        strip.layout(10, TOP, HEIGHT, 12);
        return strip;
    }

    @Test
    void suggestionIsDrawnOnlyWhileTheRangeIsSomewhereElse() {
        PianoStrip strip = strip();
        assertTrue(settle(strip, 39, -1).ghost().isEmpty()); // 没有谱子
        assertTrue(settle(strip, 39, 39).ghost().isEmpty()); // 已经在建议的位置
        List<Rect> frame = settle(strip, 51, 39).ghost(); // 高了一个八度
        assertEquals(4, frame.size());
        float left = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        for (Rect r : frame) {
            left = Math.min(left, r.x1());
            right = Math.max(right, r.x2());
            assertEquals(KeyboardTheme.COLOR_PIANO_GHOST, r.argb()); // 淡入走完之后就是主题里那个透明度
        }
        assertEquals(strip.keyLeft(39) - 2, left, 0.01);
        assertEquals(strip.keyRight(39 + 24) + 2, right, 0.01);
        assertTrue(settle(strip, 39, 39).ghost().isEmpty()); // 拖回去之后淡出
    }

    @Test
    void suggestionShowsWhenOnlyTheKeyDiffers() {
        PianoStrip strip = strip();
        List<Rect> frame = settle(strip, 39, 41).ghost(); // 同一个八度，1 = C 和 1 = D
        assertEquals(4, frame.size());
    }

    @Test
    void whiteKeysInsideTheSuggestionAreSlightlyLifted() {
        PianoStrip strip = strip();
        Recorder drawn = settle(strip, 51, 39); // 范围 C5–C7，建议 C4–C6
        assertEquals(KeyboardTheme.PIANO_GHOST_WHITE, drawn.whiteKey(strip, 39)); // 只在建议位置里
        assertEquals(KeyboardTheme.pianoKey(false, true, true), drawn.whiteKey(strip, 51)); // 两边都在：照范围里的画
        assertEquals(KeyboardTheme.pianoKey(false, true, false), drawn.whiteKey(strip, 27)); // 两边都不在
        Recorder plain = settle(strip, 51, -1); // 谱子没了：灰框淡出，琴键恢复原样
        assertEquals(KeyboardTheme.pianoKey(false, true, false), plain.whiteKey(strip, 39));
    }
}
