package io.github.ch3225.fifteenkey.core.sheet;

/**
 * 支持的拍号。长度均以十六分音符计。
 * <p>“拍”（beat）用于分割、休止符与连梁：单拍子为四分音符，6/8 为附点四分音符。
 * “主分割”（major division）是小节中部：4/4 在第 3 拍前，6/8 在两组附点四分之间；
 * 2/4、3/4 没有主分割。
 */
public enum TimeSignature {
    TWO_FOUR(2, 4, 8, 4, -1),
    THREE_FOUR(3, 4, 12, 4, -1),
    FOUR_FOUR(4, 4, 16, 4, 8),
    SIX_EIGHT(6, 8, 12, 6, 6);

    private final int numerator;
    private final int denominator;
    private final int barSixteenths;
    private final int beatSixteenths;
    private final int majorDivision;

    TimeSignature(int numerator, int denominator, int bar, int beat, int major) {
        this.numerator = numerator;
        this.denominator = denominator;
        this.barSixteenths = bar;
        this.beatSixteenths = beat;
        this.majorDivision = major;
    }

    public int numerator() {
        return numerator;
    }

    public int denominator() {
        return denominator;
    }

    /** 一小节的长度（十六分）。 */
    public int barSixteenths() {
        return barSixteenths;
    }

    /** 一拍（分组单位）的长度（十六分）：单拍子 4，6/8 为 6。 */
    public int beatSixteenths() {
        return beatSixteenths;
    }

    /** 小节中部分割点（十六分），无则为 -1。 */
    public int majorDivision() {
        return majorDivision;
    }

    /** 每小节四分拍数为 n 的 x/4 拍号（n ∈ {2,3,4}）。 */
    public static TimeSignature ofQuarterBeats(int n) {
        return switch (n) {
            case 2 -> TWO_FOUR;
            case 3 -> THREE_FOUR;
            case 4 -> FOUR_FOUR;
            default -> throw new IllegalArgumentException("unsupported beats: " + n);
        };
    }

    /**
     * 小节内位置 pos（0 &lt; pos &lt; 小节长）的节拍层级：
     * 3 = 主分割，2 = 拍点，1 = 八分位置，0 = 十六分位置。拆分音符时优先在层级高的位置切开。
     */
    public int rank(int pos) {
        if (pos == majorDivision) return 3;
        if (pos % beatSixteenths == 0) return 2;
        if (pos % 2 == 0) return 1;
        return 0;
    }

    /** 文字形式，例如 "3/4"。 */
    public String label() {
        return numerator + "/" + denominator;
    }
}
