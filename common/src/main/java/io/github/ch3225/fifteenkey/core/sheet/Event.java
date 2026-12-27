package io.github.ch3225.fifteenkey.core.sheet;

/** 小节内的一个记谱事件（音符/和弦 或 休止符）。位置与长度均以十六分音符计。 */
public sealed interface Event permits NoteEvent, RestEvent {
    /** 记谱时值（整小节休止时为全音符符号）。 */
    Duration duration();

    /** 在小节内的起始位置（十六分）。 */
    int start();

    /** 实际占用长度（十六分）；除整小节休止外等于 duration().sixteenths()。 */
    int length();
}
