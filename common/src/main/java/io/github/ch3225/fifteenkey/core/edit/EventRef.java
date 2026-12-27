package io.github.ch3225.fifteenkey.core.edit;

/**
 * 指向一个事件（和弦或显式休止）：某声部某旋律线上起点为 tick 的事件。
 *
 * @param part  声部下标
 * @param voice 旋律线下标（{@code Part.voices} 中的下标）
 * @param tick  事件起始 tick
 */
public record EventRef(int part, int voice, int tick) {
}
