package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.KeySignature;
import io.github.ch3225.fifteenkey.core.sheet.SpelledPitch;

/**
 * 音名拼写：音级字母 + 变音（八度由 MIDI 音高决定，不存）。
 *
 * @param step  0..6 = C D E F G A B
 * @param alter -2..2（重降、降、本位、升、重升）
 */
public record Spelling(int step, int alter) {
    private static final int[] STEP_PC = {0, 2, 4, 5, 7, 9, 11};

    /** step、alter 是否都在范围内。 */
    public boolean isValid() {
        return step >= 0 && step <= 6 && alter >= -2 && alter <= 2;
    }

    /** 音级 0..11；非法拼写返回 -1。 */
    public int pitchClass() {
        return isValid() ? Math.floorMod(STEP_PC[step] + alter, 12) : -1;
    }

    /** 拼写与 MIDI 音高的音级是否一致。 */
    public boolean matches(int midi) {
        return isValid() && pitchClass() == Math.floorMod(midi, 12);
    }

    /**
     * 按调号自动拼写，复用 {@link SpelledPitch#spell}（只用到音级，与音高编号的八度偏移无关）。
     *
     * @param fifths 调号 -7..7
     */
    public static Spelling auto(int midi, int fifths) {
        return of(SpelledPitch.spell(midi, new KeySignature(fifths)));
    }

    /** 由 core.sheet 的拼写结果转换（丢弃八度）。 */
    public static Spelling of(SpelledPitch p) {
        return new Spelling(p.letter(), p.alter());
    }
}
