package io.github.ch3225.fifteenkey.core.notate;

import java.util.List;

/**
 * 一个小节里的一条旋律线。
 *
 * @param voiceIndex 在 {@code Part.voices} 中的下标；该谱表没有旋律线时补出的全休止旋律线为 -1
 * @param elements   元素，按 tick 升序，首尾相接铺满小节（空隙已补休止）
 */
public record NotatedVoice(int voiceIndex, List<Element> elements) {
    public NotatedVoice {
        elements = List.copyOf(elements);
    }
}
