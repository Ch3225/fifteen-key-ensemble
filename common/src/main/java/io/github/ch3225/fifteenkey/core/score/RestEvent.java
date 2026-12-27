package io.github.ch3225.fifteenkey.core.score;

/**
 * 显式休止。通常不需要（空隙即隐式休止），只在要指定休止符位置或写法时使用。
 *
 * @param tick     起始 tick
 * @param duration 时长（tick）
 * @param tuplet   连音，可为 null
 * @param notated  记谱时值提示，可为 null
 */
public record RestEvent(int tick, int duration, Tuplet tuplet, NotatedValue notated) implements Event {
    /** 无连音、无记谱提示的休止。 */
    public static RestEvent of(int tick, int duration) {
        return new RestEvent(tick, duration, null, null);
    }
}
