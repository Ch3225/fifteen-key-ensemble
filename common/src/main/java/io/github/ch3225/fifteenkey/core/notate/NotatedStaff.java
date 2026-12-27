package io.github.ch3225.fifteenkey.core.notate;

import java.util.List;

/**
 * 一个小节里的一行谱表。
 *
 * @param staff  谱表号（单行 0；大谱表 0 = 上行、1 = 下行）
 * @param clef   谱号
 * @param voices 旋律线（按 {@code Part.voices} 顺序；至少一条）
 */
public record NotatedStaff(int staff, Clef clef, List<NotatedVoice> voices) {
    public NotatedStaff {
        voices = List.copyOf(voices);
    }
}
