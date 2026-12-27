package io.github.ch3225.fifteenkey.core.sheet;

/**
 * 记谱时值 = 基本时值 + 可选单附点。最小单位为十六分音符，因此不存在附点十六分。
 *
 * @param base   基本时值
 * @param dotted 是否单附点
 */
public record Duration(NoteValue base, boolean dotted) {
    public static final Duration WHOLE = new Duration(NoteValue.WHOLE, false);
    public static final Duration DOTTED_HALF = new Duration(NoteValue.HALF, true);
    public static final Duration HALF = new Duration(NoteValue.HALF, false);
    public static final Duration DOTTED_QUARTER = new Duration(NoteValue.QUARTER, true);
    public static final Duration QUARTER = new Duration(NoteValue.QUARTER, false);
    public static final Duration DOTTED_EIGHTH = new Duration(NoteValue.EIGHTH, true);
    public static final Duration EIGHTH = new Duration(NoteValue.EIGHTH, false);
    public static final Duration SIXTEENTH = new Duration(NoteValue.SIXTEENTH, false);

    public Duration {
        if (base == null) throw new IllegalArgumentException("base == null");
        if (dotted && base == NoteValue.SIXTEENTH) {
            throw new IllegalArgumentException("a dotted 16th is not on the 16th grid");
        }
    }

    /** 长度（十六分音符个数）。 */
    public int sixteenths() {
        int b = base.sixteenths();
        return dotted ? b + b / 2 : b;
    }

    /**
     * 能否用单个音符表示该长度；可以则返回对应时值，否则返回 null。
     * 可表示的长度：1,2,3,4,6,8,12,16,24（十六分为单位）。
     */
    public static Duration ofSixteenths(int n) {
        return switch (n) {
            case 1 -> SIXTEENTH;
            case 2 -> EIGHTH;
            case 3 -> DOTTED_EIGHTH;
            case 4 -> QUARTER;
            case 6 -> DOTTED_QUARTER;
            case 8 -> HALF;
            case 12 -> DOTTED_HALF;
            case 16 -> WHOLE;
            case 24 -> new Duration(NoteValue.WHOLE, true);
            default -> null;
        };
    }

    @Override
    public String toString() {
        return (dotted ? "dotted " : "") + base.name().toLowerCase();
    }
}
