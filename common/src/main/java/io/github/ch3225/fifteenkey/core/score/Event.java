package io.github.ch3225.fifteenkey.core.score;

/**
 * 旋律线上的事件。tick / duration 是实际发声时间（连音已按比例折算），
 * {@link #tuplet()} 与 {@link #notated()} 只是记谱提示，不影响播放。
 */
public sealed interface Event permits ChordEvent, RestEvent {
    /** 起始 tick。 */
    int tick();

    /** 时长（tick，应 &gt; 0）。 */
    int duration();

    /** 所属连音；null 表示不在连音中。 */
    Tuplet tuplet();

    /** 记谱时值提示；null 表示由记谱层自动决定。 */
    NotatedValue notated();

    /** 结束 tick = tick + duration。 */
    default int endTick() {
        return tick() + duration();
    }
}
