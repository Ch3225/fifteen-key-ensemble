package io.github.ch3225.fifteenkey.core.score;

/**
 * 渐强/渐弱记号（发夹，属于声部）。
 *
 * @param tick      起点（≥ 0）
 * @param endTick   终点（&gt; tick）
 * @param crescendo true = 渐强，false = 渐弱
 */
public record Hairpin(int tick, int endTick, boolean crescendo) {
}
