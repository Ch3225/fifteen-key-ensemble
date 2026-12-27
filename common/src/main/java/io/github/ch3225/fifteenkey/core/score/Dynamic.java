package io.github.ch3225.fifteenkey.core.score;

/**
 * 力度等级 ppp..fff。code 用于序列化；velocity 是建议力度（编辑器按力度记号写入音符力度时使用，
 * 播放只看音符自身的 velocity）。
 */
public enum Dynamic {
    PPP(0, 16), PP(1, 33), P(2, 49), MP(3, 64), MF(4, 80), F(5, 96), FF(6, 112), FFF(7, 127);

    private final int code;
    private final int velocity;

    Dynamic(int code, int velocity) {
        this.code = code;
        this.velocity = velocity;
    }

    public int code() {
        return code;
    }

    /** 建议力度 0..127。 */
    public int velocity() {
        return velocity;
    }

    public static Dynamic fromCode(int code) {
        for (Dynamic d : values()) {
            if (d.code == code) return d;
        }
        throw new IllegalArgumentException("unknown dynamic code " + code);
    }
}
