package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.StaffType;

import java.util.List;

/**
 * 一个声部的记谱结果（只有音乐上的决定，没有几何坐标）。
 *
 * @param partIndex 声部下标
 * @param staffType 谱表类型
 * @param measures  小节（所有声部数量相同）
 */
public record NotatedPart(int partIndex, StaffType staffType, List<NotatedMeasure> measures) {
    public NotatedPart {
        measures = List.copyOf(measures);
    }
}
