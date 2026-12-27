package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.List;

/**
 * 音符或和弦：一个或多个同时开始、时长相同的音。
 *
 * @param tick     起始 tick
 * @param duration 时长（tick）
 * @param pitches  音高（至少一个；不能为空列表）
 * @param velocity 力度 0..127（与 Music Maker 的音量字节一致，0 = 无声）
 * @param tuplet   连音，可为 null
 * @param notated  记谱时值提示，可为 null
 */
public record ChordEvent(int tick, int duration, List<NotePitch> pitches, int velocity, Tuplet tuplet,
                         NotatedValue notated) implements Event {
    public ChordEvent {
        pitches = List.copyOf(pitches);
        if (pitches.isEmpty()) throw new IllegalArgumentException("chord needs at least one pitch");
    }

    /** 由 MIDI 音高构造（无拼写、延音线、滑音、连音、记谱提示）。 */
    public static ChordEvent of(int tick, int duration, int velocity, int... midis) {
        List<NotePitch> ps = new ArrayList<>(midis.length);
        for (int m : midis) {
            ps.add(NotePitch.of(m));
        }
        return new ChordEvent(tick, duration, ps, velocity, null, null);
    }

    /** 是否包含该 MIDI 音高。 */
    public boolean contains(int midi) {
        for (NotePitch p : pitches) {
            if (p.midi() == midi) return true;
        }
        return false;
    }
}
