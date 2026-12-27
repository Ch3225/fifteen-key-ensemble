package io.github.ch3225.fifteenkey.core.sheet;

/**
 * 拼写后的音名：字母 + 升降 + 八度。
 *
 * @param letter 0..6 = C D E F G A B
 * @param alter  +1 升、0 本位、-1 降
 * @param octave 八度号（MIDI 编号约定：MIDI 60 的 C 为 4，即中央 C = C4）
 */
public record SpelledPitch(int letter, int alter, int octave) {
    private static final String LETTERS = "CDEFGAB";
    /** 各字母的自然音级（半音）。 */
    static final int[] LETTER_PC = {0, 2, 4, 5, 7, 9, 11};

    /** 全局自然音级序号（octave*7+letter），用于计算谱表位置。 */
    public int diatonicStep() {
        return octave * 7 + letter;
    }

    /** 文字名，如 "F#4"、"Bb3"、"E4"。 */
    public String name() {
        String acc = alter > 0 ? "#".repeat(alter) : "b".repeat(-alter);
        return LETTERS.charAt(letter) + acc + octave;
    }

    /**
     * 在给定调号下拼写音高：
     * 调内音按调号拼写（如 F# 大调的 E#）；调外白键音写本位音；
     * 调外黑键音：升号调与 C 大调写成下方字母升高，降号调写成上方字母降低。
     */
    public static SpelledPitch spell(int pitch, KeySignature key) {
        int pc = Math.floorMod(pitch, 12);
        int letter = -1, alter = 0;
        for (int l = 0; l < 7; l++) {
            int a = key.alterOf(l);
            if (Math.floorMod(LETTER_PC[l] + a, 12) == pc) {
                letter = l;
                alter = a;
                break;
            }
        }
        if (letter < 0) {
            for (int l = 0; l < 7; l++) if (LETTER_PC[l] == pc) letter = l;
            if (letter < 0) {
                if (key.fifths() >= 0) {
                    letter = indexOfPc(pc - 1);
                    alter = 1;
                } else {
                    letter = indexOfPc(pc + 1);
                    alter = -1;
                }
            }
        }
        // pitch 为 MIDI 编号（60 = C4）；pitch - alter 即该字母自然音的 MIDI 值，B#/Cb 边界由此自动正确
        int octave = Math.floorDiv(pitch - alter, 12) - 1;
        return new SpelledPitch(letter, alter, octave);
    }

    private static int indexOfPc(int pc) {
        int p = Math.floorMod(pc, 12);
        for (int l = 0; l < 7; l++) if (LETTER_PC[l] == p) return l;
        throw new IllegalStateException();
    }
}
