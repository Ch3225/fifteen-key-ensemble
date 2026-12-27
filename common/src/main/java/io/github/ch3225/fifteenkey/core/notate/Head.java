package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.Spelling;

/**
 * 一个符头。
 *
 * @param midi          MIDI 音高
 * @param spelling      拼写（不为 null：事件里存的，或 {@code Spelling.auto(midi, 本小节调号)}）
 * @param staffPosition 谱表位置（0 = 最下线，按本谱表的谱号）
 * @param shown         要印出的变音记号（规则见 {@link Notator}）
 * @param tieToNext     有延音线连到下一个符头（同一旋律线的下一个元素中的同音高）
 * @param tieFromPrev   由前一个符头的延音线连过来
 */
public record Head(int midi, Spelling spelling, int staffPosition, Accidental shown, boolean tieToNext,
                   boolean tieFromPrev) {
}
