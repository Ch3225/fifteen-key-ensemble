package io.github.ch3225.fifteenkey.core.score;

import java.util.List;

/**
 * 一条旋律线：同一行谱表上互不重叠、按 tick 升序的事件序列。未被事件覆盖的时间是隐式休止。
 *
 * @param staff  所在谱表（单行谱表为 0；大谱表 0 = 上行、1 = 下行）
 * @param events 事件
 */
public record Voice(int staff, List<Event> events) {
    public Voice {
        events = List.copyOf(events);
    }

    /** 最大结束 tick（空旋律线为 0）。 */
    public int endTick() {
        int end = 0;
        for (Event e : events) {
            end = Math.max(end, e.endTick());
        }
        return end;
    }
}
