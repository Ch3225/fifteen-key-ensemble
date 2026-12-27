package io.github.ch3225.fifteenkey.core.score;

/** 谱表类型。code 用于序列化，与枚举顺序无关。 */
public enum StaffType {
    /** 单行高音谱表（只有 staff 0）。 */
    SINGLE_TREBLE(0, 1),
    /** 单行低音谱表（只有 staff 0）。 */
    SINGLE_BASS(1, 1),
    /** 大谱表：staff 0 = 高音谱表，staff 1 = 低音谱表。 */
    GRAND(2, 2);

    private final int code;
    private final int staffCount;

    StaffType(int code, int staffCount) {
        this.code = code;
        this.staffCount = staffCount;
    }

    public int code() {
        return code;
    }

    /** 谱表行数。 */
    public int staffCount() {
        return staffCount;
    }

    public static StaffType fromCode(int code) {
        for (StaffType t : values()) {
            if (t.code == code) return t;
        }
        throw new IllegalArgumentException("unknown staff type code " + code);
    }
}
