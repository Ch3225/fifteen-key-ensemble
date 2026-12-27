package io.github.ch3225.fifteenkey.core.score;

/**
 * 和弦中的一个音。
 *
 * @param midi     MIDI 音高 0..127（60 = 中央 C）
 * @param spelling 音名拼写；null = 按调号自动拼写（见 {@link Spelling#auto}）
 * @param tieNext  延音线：连到同一旋律线下一个事件中的同音高（下一个事件须紧接本事件结束）
 * @param gliss    滑音（从本音滑向目标音），可为 null
 */
public record NotePitch(int midi, Spelling spelling, boolean tieNext, Glissando gliss) {
    /** 只有音高的音。 */
    public static NotePitch of(int midi) {
        return new NotePitch(midi, null, false, null);
    }

    /** 修改延音线后的副本。 */
    public NotePitch withTie(boolean tie) {
        return new NotePitch(midi, spelling, tie, gliss);
    }
}
