package io.github.ch3225.fifteenkey.core.sheet;

/**
 * Music Maker 乐谱中的一个音符（原始网格数据）。
 *
 * @param pitch  音高 = MIDI 音符编号（Music Maker 中有效范围 21..116），60 = 中央 C（C4）
 * @param time   起始格（slot），≥0
 * @param length 持续格数，≥1
 * @param volume 音量（记谱不使用，仅保留）
 */
public record SheetNote(int pitch, int time, int length, int volume) {
    public SheetNote {
        if (time < 0) throw new IllegalArgumentException("time < 0: " + time);
        if (length < 1) throw new IllegalArgumentException("length < 1: " + length);
    }
}
