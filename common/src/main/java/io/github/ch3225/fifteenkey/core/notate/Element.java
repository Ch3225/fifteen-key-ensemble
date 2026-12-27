package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.Tuplet;

import java.util.List;

/**
 * 小节里一条旋律线上的一个元素（一个音符/和弦或一个休止符）。
 *
 * @param kind         NOTE 或 REST
 * @param tick         起始 tick（绝对）
 * @param duration     实际时长（tick）；同一旋律线、同一小节的元素首尾相接、铺满小节
 * @param value        记谱时值（连音时为名义时值，例如八分三连音为八分音符）
 * @param tuplet       所属连音（照搬事件），没有为 null
 * @param wholeBarRest 整小节休止（画居中的全休止符，忽略 value）
 * @param heads        符头（按 MIDI 升序；休止为空）
 * @param beamGroup    符杠组号，-1 = 不连；同一旋律线、同一小节内号相同的元素连在一起
 * @param stemUp       符干朝上（休止符无意义，恒为 false；全音符不画符干）
 * @param sourceEvent  在 {@code Voice.events} 中的下标；补出的休止为 -1
 * @param pieceIndex   该事件（或该段空白）拆分后的第几片，第一片为 0
 */
public record Element(Kind kind, int tick, int duration, NotatedValue value, Tuplet tuplet, boolean wholeBarRest,
                      List<Head> heads, int beamGroup, boolean stemUp, int sourceEvent, int pieceIndex) {
    public enum Kind { NOTE, REST }

    public Element {
        heads = List.copyOf(heads);
    }

    public int endTick() {
        return tick + duration;
    }

    public boolean isRest() {
        return kind == Kind.REST;
    }
}
