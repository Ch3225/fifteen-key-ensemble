package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.List;

/**
 * 大调调号，fifths &gt; 0 为升号个数，&lt; 0 为降号个数。
 * 主音到调号采用变音记号较少的常规写法：C G D A E B F#(6#) 用升号，
 * Db(5b) Ab(4b) Eb(3b) Bb(2b) F(1b) 用降号；6 个变音记号时取 F# 而非 Gb。
 */
public record KeySignature(int fifths) {
    private static final int[] FIFTHS_BY_TONIC = {0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5};
    /** 升号顺序 F C G D A E B（字母序号）。 */
    private static final int[] SHARP_ORDER = {3, 0, 4, 1, 5, 2, 6};
    /** 降号顺序 B E A D G C F。 */
    private static final int[] FLAT_ORDER = {6, 2, 5, 1, 4, 0, 3};
    /** 高音谱表上升号/降号的谱表位置（0 = 第一线，4 = 第三线）；低音谱表整体低 2。 */
    private static final int[] TREBLE_SHARP_POS = {8, 5, 9, 6, 3, 7, 4};
    private static final int[] TREBLE_FLAT_POS = {4, 7, 3, 6, 2, 5, 1};
    private static final String[] TONIC_NAMES = {"C", "Db", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};

    public KeySignature {
        if (fifths < -7 || fifths > 7) throw new IllegalArgumentException("fifths out of range");
    }

    /** 由大调主音音级（0..11）得到调号。 */
    public static KeySignature forMajorTonic(int tonicPitchClass) {
        return new KeySignature(FIFTHS_BY_TONIC[Math.floorMod(tonicPitchClass, 12)]);
    }

    /** 该字母（0..6 = C..B）在调号中的升降值。 */
    public int alterOf(int letter) {
        int[] order = fifths > 0 ? SHARP_ORDER : FLAT_ORDER;
        for (int i = 0; i < Math.abs(fifths); i++) {
            if (order[i] == letter) return fifths > 0 ? 1 : -1;
        }
        return 0;
    }

    /** 调号中的记号种类：SHARP / FLAT / NONE。 */
    public Accidental type() {
        return fifths > 0 ? Accidental.SHARP : fifths < 0 ? Accidental.FLAT : Accidental.NONE;
    }

    /** 按书写顺序给出各调号记号在该谱表上的位置（0 = 最下线，每升一格 +1）。 */
    public List<Integer> positions(StaffLayout.Clef clef) {
        int[] pos = fifths > 0 ? TREBLE_SHARP_POS : TREBLE_FLAT_POS;
        int shift = clef == StaffLayout.Clef.BASS ? -2 : 0;
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < Math.abs(fifths); i++) out.add(pos[i] + shift);
        return out;
    }

    /** 主音名（升号调用 #，降号调用 b），如 "F#"、"Bb"。 */
    public String tonicName() {
        for (int pc = 0; pc < 12; pc++) if (FIFTHS_BY_TONIC[pc] == fifths) return TONIC_NAMES[pc];
        return "?";
    }
}
