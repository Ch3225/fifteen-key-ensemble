package io.github.ch3225.fifteenkey.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 演奏界面的快捷键（决策 #45）：挪十五键的那几个键，和只有放自己的谱子时才有用的那几个键。 */
class FifteenKeyboardKeysTest {
    private static final int SHIFT = 1;
    private static final int Y = 89; // 第一个音键：弹出来的就是 pos
    private static final int C4 = 60 - 21;

    /** 记下最后弹的是哪个音。 */
    private static final class LastNote implements FifteenKeyboard.Sound {
        int note = -1;

        @Override
        public void play(int noteId, float volume) {
            note = noteId;
        }

        @Override
        public void stop(int noteId) {
        }
    }

    private final LastNote sound = new LastNote();

    /**
     * 位置在界面之间是记住的，所以每个用例先用 Shift+F 回到默认位置。
     * 这里说的是不出音域时的快捷键；“超出音域”默认开着（决策 #64），所以先关掉（它的行为在 KeyboardSwitchesTest）。
     */
    private FifteenKeyboard keyboard(int minOctave, int maxOctave) {
        KeyboardMemory.switches(false, false);
        FifteenKeyboard keyboard = new FifteenKeyboard(sound, minOctave, maxOctave);
        keyboard.keyPressed('F', SHIFT);
        return keyboard;
    }

    /** 十五键现在的位置：按一下第一个键，看弹出来的是哪个音。 */
    private int position(FifteenKeyboard keyboard) {
        keyboard.keyPressed(Y, 0);
        keyboard.keyReleased(Y);
        return sound.note;
    }

    @Test
    void shiftFGoesBackToTheDefaultPosition() {
        FifteenKeyboard keyboard = keyboard(0, 7);
        assertEquals(C4, position(keyboard));
        keyboard.keyPressed('D', 0);
        keyboard.keyPressed('W', 0);
        assertEquals(C4 + 13, position(keyboard));
        assertTrue(keyboard.keyPressed('F', SHIFT));
        assertEquals(C4, position(keyboard));
    }

    @Test
    void aAndDMoveAnOctaveAndWAndSMoveASemitone() {
        FifteenKeyboard keyboard = keyboard(0, 7);
        assertTrue(keyboard.keyPressed('D', 0));
        assertEquals(C4 + 12, position(keyboard));
        assertTrue(keyboard.keyPressed('A', 0));
        assertEquals(C4, position(keyboard));
        assertTrue(keyboard.keyPressed(']', 0));
        assertTrue(keyboard.keyPressed('[', 0));
        assertEquals(C4, position(keyboard));
        assertTrue(keyboard.keyPressed('W', 0));
        assertEquals(C4 + 1, position(keyboard));
        assertTrue(keyboard.keyPressed('S', 0));
        assertTrue(keyboard.keyPressed('S', 0));
        assertEquals(C4 - 1, position(keyboard));
    }

    @Test
    void keysStopAtTheEndsOfTheInstrument() {
        FifteenKeyboard keyboard = keyboard(3, 5); // 能放第一个键的范围：36 ~ 47
        assertEquals(C4, position(keyboard));
        keyboard.keyPressed('D', 0); // 高一个八度放不下
        assertEquals(C4, position(keyboard));
        for (int i = 0; i < 20; i++) {
            keyboard.keyPressed('W', 0);
        }
        assertEquals(47, position(keyboard));
        for (int i = 0; i < 20; i++) {
            keyboard.keyPressed('S', 0);
        }
        assertEquals(36, position(keyboard));
    }

    @Test
    void keysThatNeedAScoreDoNothingWithoutOne() {
        FifteenKeyboard keyboard = keyboard(0, 7);
        for (int key : new int[]{'F', 'R', 'T', 'Z', 'X', ' '}) {
            assertFalse(keyboard.keyPressed(key, 0));
        }
        assertEquals(C4, position(keyboard));
    }

    @Test
    void partKeysWalkThroughTheListAndWrapAround() {
        // 三个声部：只听(−1)、0、1、2
        assertEquals(0, FifteenKeyboard.stepPart(-1, 3, 1));
        assertEquals(2, FifteenKeyboard.stepPart(1, 3, 1));
        assertEquals(-1, FifteenKeyboard.stepPart(2, 3, 1));
        assertEquals(2, FifteenKeyboard.stepPart(-1, 3, -1));
        assertEquals(-1, FifteenKeyboard.stepPart(0, 3, -1));
    }
}
