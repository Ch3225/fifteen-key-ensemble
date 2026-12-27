package io.github.ch3225.fifteenkey.core.notate;

/**
 * 要显示的变音记号。NONE 表示不显示。
 * 比 {@code core.sheet.Accidental} 多了重升、重降（{@link io.github.ch3225.fifteenkey.core.score.Spelling} 允许 ±2）。
 */
public enum Accidental {
    NONE, SHARP, FLAT, NATURAL, DOUBLE_SHARP, DOUBLE_FLAT;

    /** 由升降值（-2..2）得到要显示的记号（0 → 还原号）。 */
    public static Accidental forAlter(int alter) {
        return switch (alter) {
            case 2 -> DOUBLE_SHARP;
            case 1 -> SHARP;
            case 0 -> NATURAL;
            case -1 -> FLAT;
            case -2 -> DOUBLE_FLAT;
            default -> throw new IllegalArgumentException("unsupported alter: " + alter);
        };
    }
}
