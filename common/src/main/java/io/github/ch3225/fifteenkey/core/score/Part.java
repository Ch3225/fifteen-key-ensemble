package io.github.ch3225.fifteenkey.core.score;

import java.util.List;
import java.util.Objects;

/**
 * 声部（一件乐器）。名称为 null 时按空串处理。
 *
 * @param name              名称
 * @param defaultInstrument 默认乐器（Music Maker 乐器编号，≥ 0）
 * @param staffType         谱表类型
 * @param voices            旋律线；每行谱表最多 {@link #MAX_VOICES_PER_STAFF} 条
 * @param dynamics          力度记号
 * @param hairpins          渐强/渐弱
 */
public record Part(String name, int defaultInstrument, StaffType staffType, List<Voice> voices,
                   List<DynamicMark> dynamics, List<Hairpin> hairpins) {
    /** 每行谱表最多的旋律线数。 */
    public static final int MAX_VOICES_PER_STAFF = 4;

    public Part {
        name = name == null ? "" : name;
        Objects.requireNonNull(staffType, "staffType");
        voices = List.copyOf(voices);
        dynamics = List.copyOf(dynamics);
        hairpins = List.copyOf(hairpins);
    }

    /** 没有力度记号的声部。 */
    public Part(String name, int defaultInstrument, StaffType staffType, List<Voice> voices) {
        this(name, defaultInstrument, staffType, voices, List.of(), List.of());
    }
}
