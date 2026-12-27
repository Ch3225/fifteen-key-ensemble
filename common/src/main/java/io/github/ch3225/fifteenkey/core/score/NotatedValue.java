package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.Duration;

/**
 * 记谱时值提示（只影响显示）：基本时值 + 附点数。实际时长以事件的 duration 为准；
 * 若给出，应满足 名义时长 × normal = duration × actual（无连音时即 名义时长 = duration）。
 *
 * @param type 0 全音符、1 二分、2 四分、3 八分、4 十六分、5 三十二分、6 六十四分
 * @param dots 附点数 0..3
 */
public record NotatedValue(int type, int dots) {
    public static final int WHOLE = 0;
    public static final int HALF = 1;
    public static final int QUARTER = 2;
    public static final int EIGHTH = 3;
    public static final int SIXTEENTH = 4;
    public static final int THIRTY_SECOND = 5;
    public static final int SIXTY_FOURTH = 6;

    /** type、dots 是否在范围内。 */
    public boolean isValid() {
        return type >= WHOLE && type <= SIXTY_FOURTH && dots >= 0 && dots <= 3;
    }

    /** 名义时长（tick，不含连音比例）；非法或不是整数 tick（如双附点六十四分）时返回 -1。 */
    public int nominalTicks() {
        if (!isValid()) return -1;
        int part = (4 * Score.PPQ) >> type;
        int total = part;
        for (int d = 0; d < dots; d++) {
            if (part % 2 != 0) return -1;
            part /= 2;
            total += part;
        }
        return total;
    }

    /** 由 core.sheet 的记谱时值（十六分网格）转换。 */
    public static NotatedValue of(Duration d) {
        int t = switch (d.base()) {
            case WHOLE -> 0;
            case HALF -> 1;
            case QUARTER -> 2;
            case EIGHTH -> 3;
            case SIXTEENTH -> 4;
        };
        return new NotatedValue(t, d.dotted() ? 1 : 0);
    }
}
