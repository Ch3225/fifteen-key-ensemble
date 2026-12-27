package io.github.ch3225.fifteenkey.core.sheet;

/** 基本时值（不含附点），以十六分音符为单位计长度。 */
public enum NoteValue {
    WHOLE(16), HALF(8), QUARTER(4), EIGHTH(2), SIXTEENTH(1);

    private final int sixteenths;

    NoteValue(int sixteenths) {
        this.sixteenths = sixteenths;
    }

    /** 该时值等于多少个十六分音符。 */
    public int sixteenths() {
        return sixteenths;
    }

    /** 是否带符尾/可连梁（八分及更短）。 */
    public boolean isFlagged() {
        return this == EIGHTH || this == SIXTEENTH;
    }
}
