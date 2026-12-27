package io.github.ch3225.fifteenkey.core.score;

import java.util.Objects;

/**
 * 力度记号（属于声部）。
 *
 * @param tick  位置（≥ 0）
 * @param level 力度等级
 */
public record DynamicMark(int tick, Dynamic level) {
    public DynamicMark {
        Objects.requireNonNull(level, "level");
    }
}
