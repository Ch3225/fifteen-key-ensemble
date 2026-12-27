package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;

/**
 * "将要放下的音符"（半透明预览）。
 *
 * @param staff            谱表号（单行 0；大谱表 0 上 / 1 下）
 * @param tick             绝对 tick（通常是 snapTick 的结果）
 * @param staffPosition    谱表位置（0 = 最下线）
 * @param value            时值
 * @param accidentalOrNone 要画的变音记号；{@link Accidental#NONE} 或 null 表示不画
 */
public record Ghost(int staff, int tick, int staffPosition, NotatedValue value, Accidental accidentalOrNone) {
}
