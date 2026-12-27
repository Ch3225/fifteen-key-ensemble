package io.github.ch3225.fifteenkey.core.sheet;

/** 变音记号。NONE 表示不显示。 */
public enum Accidental {
    NONE, SHARP, FLAT, NATURAL;

    /** 由升降值（+1/0/-1）得到要显示的记号（0 → 还原号）。 */
    public static Accidental forAlter(int alter) {
        return switch (alter) {
            case 1 -> SHARP;
            case -1 -> FLAT;
            case 0 -> NATURAL;
            default -> throw new IllegalArgumentException("unsupported alter: " + alter);
        };
    }
}
