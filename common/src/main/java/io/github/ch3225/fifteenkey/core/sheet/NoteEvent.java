package io.github.ch3225.fifteenkey.core.sheet;

import java.util.List;

/**
 * 音符或和弦（同一起始时间的多个音高）。
 *
 * @param pitches         升序且去重的音高
 * @param duration        记谱时值
 * @param start           小节内起始位置（十六分）
 * @param tieToNext       是否用连音线（tie）连到下一个事件
 * @param tieFromPrevious 是否由上一个事件连过来（重复记号、临时记号不再标）
 * @param sourceIndices   对应 {@link SheetData#notes()} 中的下标
 */
public record NoteEvent(List<Integer> pitches, Duration duration, int start,
                        boolean tieToNext, boolean tieFromPrevious, List<Integer> sourceIndices)
        implements Event {
    public NoteEvent {
        pitches = List.copyOf(pitches);
        sourceIndices = List.copyOf(sourceIndices);
        if (pitches.isEmpty()) throw new IllegalArgumentException("pitches empty");
    }

    @Override
    public int length() {
        return duration.sixteenths();
    }
}
