package io.github.ch3225.fifteenkey.core.sheet;

import java.util.List;

/**
 * 一个小节。
 *
 * @param index         小节序号（0 起）
 * @param timeSignature 拍号
 * @param events        按时间顺序的事件，总长恰为一小节
 * @param beamGroups    与 events 一一对应的连梁组号；-1 表示不连梁（单独的八分/十六分画符尾）
 * @param isFinal       是否最后一小节（画终止线）
 */
public record Measure(int index, TimeSignature timeSignature, List<Event> events,
                      List<Integer> beamGroups, boolean isFinal) {
    public Measure {
        events = List.copyOf(events);
        beamGroups = List.copyOf(beamGroups);
        if (events.size() != beamGroups.size()) throw new IllegalArgumentException("size mismatch");
    }

    /** 本小节在全曲中的起始位置（十六分）。 */
    public int absoluteStart() {
        return index * timeSignature.barSixteenths();
    }
}
