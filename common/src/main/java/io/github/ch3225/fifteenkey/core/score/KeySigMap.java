package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.KeySignature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 调号表：在 tick 处更换调号（fifths −7..7，正为升号数、负为降号数）。第一个变化之前为 C 大调。
 * 不可变；构造时校验，非法抛 {@link IllegalArgumentException}。
 */
public final class KeySigMap {
    /** 从 tick 起使用该调号。 */
    public record Change(int tick, int fifths) {
    }

    /** 全曲 C 大调。 */
    public static final KeySigMap C_MAJOR = new KeySigMap(List.of());

    private final List<Change> changes;

    public KeySigMap(List<Change> changes) {
        List<Change> cs = new ArrayList<>(changes);
        cs.sort(Comparator.comparingInt(Change::tick));
        for (int i = 0; i < cs.size(); i++) {
            Change c = cs.get(i);
            if (c.tick() < 0) throw new IllegalArgumentException("key signature at negative tick " + c.tick());
            if (c.fifths() < -7 || c.fifths() > 7) throw new IllegalArgumentException("fifths out of range " + c.fifths());
            if (i > 0 && c.tick() == cs.get(i - 1).tick()) {
                throw new IllegalArgumentException("two key signatures at tick " + c.tick());
            }
        }
        this.changes = List.copyOf(cs);
    }

    /** 调号变化（按 tick 升序）。 */
    public List<Change> changes() {
        return changes;
    }

    /** 该 tick 处的调号（升降号数）。 */
    public int fifthsAt(int tick) {
        int f = 0;
        for (Change c : changes) {
            if (c.tick() <= tick) f = c.fifths();
            else break;
        }
        return f;
    }

    /** 该 tick 处的调号（core.sheet 的表示，供拼写与排版复用）。 */
    public KeySignature keyAt(int tick) {
        return new KeySignature(fifthsAt(tick));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof KeySigMap k && changes.equals(k.changes);
    }

    @Override
    public int hashCode() {
        return changes.hashCode();
    }

    @Override
    public String toString() {
        return "KeySigMap" + changes;
    }
}
