package io.github.ch3225.fifteenkey.core.notate;

import java.util.List;

/**
 * 一个小节。
 *
 * @param index       小节序号（列表下标，0 起；有弱起时弱起小节 = 0）
 * @param number      印在谱上的小节号：弱起小节 = 0（不印）；有弱起时第一个整小节 = 1，没有弱起时第一个小节 = 1
 * @param pickup      是否是弱起小节（比拍号的整小节短，没有自己的拍号）
 * @param startTick   起点 tick
 * @param lengthTicks 实际长度 tick（弱起小节 = 弱起长度）
 * @param metricStartTick 拍子强弱的相对起点：普通小节 = startTick，弱起小节 = 起点 + 弱起长度 - 整小节长（靠右对齐，负数）
 * @param num         拍号分子
 * @param den         拍号分母
 * @param fifths      调号（取小节起点处的调号，全小节适用）
 * @param showTimeSig 需要印拍号（第一小节、拍号变化处；弱起小节印第一个拍号，其后的第一个整小节不再印）
 * @param showKeySig  需要印调号（第一小节、调号变化处；C 大调时排版画不出东西）
 * @param staves      各行谱表（数量 = 谱表类型的行数）
 */
public record NotatedMeasure(int index, int number, boolean pickup, int startTick, int lengthTicks,
                             int metricStartTick, int num, int den, int fifths,
                             boolean showTimeSig, boolean showKeySig, List<NotatedStaff> staves) {
    public NotatedMeasure {
        staves = List.copyOf(staves);
    }

    public int endTick() {
        return startTick + lengthTicks;
    }
}
