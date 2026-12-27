package io.github.ch3225.fifteenkey.core.sheet;

/** 音高与 十五键键位的映射。 */
public final class KeyMapping {
    /** 15 键相对基准音 pos 的半音偏移（两个八度的大调音阶 + 高八度主音）。 */
    public static final int[] FIFTEEN_KEY_OFFSETS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};

    private KeyMapping() {
    }

    /**
     * 音高对应的 15 键下标（0..14）；超出范围或不在以 pos 为主音的大调音阶内时返回 -1。
     *
     * @param pitch 音高（MIDI 编号，60 = 中央 C）
     * @param pos   第 0 键的音高（MIDI 编号，例如 C4 为主音时 pos = 60，则 pitch 60 → 0，pitch 72 → 7）
     */
    public static int toFifteenKey(int pitch, int pos) {
        int d = pitch - pos;
        for (int i = 0; i < FIFTEEN_KEY_OFFSETS.length; i++) {
            if (FIFTEEN_KEY_OFFSETS[i] == d) return i;
        }
        return -1;
    }
}
