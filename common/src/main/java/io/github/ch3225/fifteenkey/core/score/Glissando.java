package io.github.ch3225.fifteenkey.core.score;

import java.util.Objects;

/**
 * 滑音：从所在音滑到目标音（在该音结束时到达）。
 *
 * @param targetMidi 目标 MIDI 音高 0..127
 * @param type       滑音方式
 */
public record Glissando(int targetMidi, Type type) {
    public Glissando {
        Objects.requireNonNull(type, "type");
    }

    /** 滑音方式。code 用于序列化。 */
    public enum Type {
        /** 连续滑音（弯音）。 */
        STRAIGHT(0),
        /** 半音阶滑奏：逐个半音经过。 */
        CHROMATIC(1);

        private final int code;

        Type(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }

        public static Type fromCode(int code) {
            for (Type t : values()) {
                if (t.code == code) return t;
            }
            throw new IllegalArgumentException("unknown glissando type code " + code);
        }
    }
}
