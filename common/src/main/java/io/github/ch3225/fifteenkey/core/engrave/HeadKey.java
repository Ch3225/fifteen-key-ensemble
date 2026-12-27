package io.github.ch3225.fifteenkey.core.engrave;

/**
 * 标识一个符头：声部里第 voiceIndex 条旋律线（{@code Part.voices}）上、起点为 eventTick 的那个事件中音高为 midi 的音。
 * 一个事件被拆成多片（跨小节、延音）时，各片的符头 key 相同。
 */
public record HeadKey(int voiceIndex, int eventTick, int midi) {
}
