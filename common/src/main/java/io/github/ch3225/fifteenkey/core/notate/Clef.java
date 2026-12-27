package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.StaffType;

/**
 * 谱号。谱表位置约定：0 = 最下面一线，每上一格（线或间）+1，{@link #MIDDLE_LINE} = 中间线，8 = 最上线。
 * 与 {@code core.sheet.StaffLayout.Clef} 数值一致（高音谱表最下线 E4，低音谱表 G2）。
 */
public enum Clef {
    TREBLE(30), BASS(18);

    /** 中间线的谱表位置。 */
    public static final int MIDDLE_LINE = 4;

    private final int bottomLineStep;

    Clef(int bottomLineStep) {
        this.bottomLineStep = bottomLineStep;
    }

    /** 最下线对应的全局自然音级序号（八度 × 7 + 字母，E4 = 30，G2 = 18）。 */
    public int bottomLineStep() {
        return bottomLineStep;
    }

    /** 某声部类型第 staff 行谱表的谱号：SINGLE_BASS 与 GRAND 的第 1 行为低音谱号，其余为高音谱号。 */
    public static Clef forStaff(StaffType type, int staff) {
        if (type == StaffType.SINGLE_BASS) return BASS;
        if (type == StaffType.GRAND && staff == 1) return BASS;
        return TREBLE;
    }
}
