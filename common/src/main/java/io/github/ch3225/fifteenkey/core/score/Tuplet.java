package io.github.ch3225.fifteenkey.core.score;

/**
 * 连音：actual 个音占 normal 个同类音的时值（三连音 = 3:2）。只是记谱信息，
 * 事件的 duration 已经是折算后的实际时长（例如八分三连音 = 160 tick）。
 *
 * @param actual  实际音数（≥ 1）
 * @param normal  正常音数（≥ 1）
 * @param groupId 连音组编号（同一旋律线内编号相同的事件属于同一组），≥ 0
 */
public record Tuplet(int actual, int normal, int groupId) {
}
