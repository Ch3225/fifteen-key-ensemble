package io.github.ch3225.fifteenkey.core.sheet;

/**
 * 休止符。
 *
 * @param duration     记谱时值；整小节休止时固定为全音符（任何拍号下都画全休止符并居中）
 * @param start        小节内起始位置（十六分）
 * @param length       实际长度（十六分）
 * @param wholeBarRest 是否整小节休止
 */
public record RestEvent(Duration duration, int start, int length, boolean wholeBarRest) implements Event {
}
