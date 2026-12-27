package io.github.ch3225.fifteenkey.core.play;

import java.util.Arrays;

/**
 * 每个声部的混音设置：音量（0–100 %，默认 100）和开关（默认开，关 = 这个声部不发声）。
 * 不可变；下标 = 声部序号（从 0 起），超出数组长度的声部取默认值（100 %、开）。
 *
 * <p>属于“播放的那一边”（比如某个合奏音乐盒），不属于总谱本身。服务端在开始播放时把它连同乐器一起发给客户端，
 * 播放中改动时发更新消息；客户端把每个音的音量乘上 {@link #gain}，关掉的声部什么都不发。</p>
 */
public final class PartMix {
    /** 音量的上限（百分数）。 */
    public static final int MAX_PERCENT = 100;
    /** 全部默认（100 %、开）。 */
    public static final PartMix DEFAULT = new PartMix(new int[0], new boolean[0]);

    private final int[] volumes;
    private final boolean[] enabled;

    /** 数组会被复制；音量截到 0..100。 */
    public PartMix(int[] volumes, boolean[] enabled) {
        int[] v = volumes == null ? new int[0] : volumes.clone();
        for (int i = 0; i < v.length; i++) {
            v[i] = Math.max(0, Math.min(MAX_PERCENT, v[i]));
        }
        this.volumes = v;
        this.enabled = enabled == null ? new boolean[0] : enabled.clone();
    }

    /** 数组的有效长度（两个数组里较长的那个）；之后的声部都是默认值。 */
    public int size() {
        return Math.max(volumes.length, enabled.length);
    }

    /** 第 part 个声部（从 0 起）的音量百分数。 */
    public int volumePercent(int part) {
        return part >= 0 && part < volumes.length ? volumes[part] : MAX_PERCENT;
    }

    /** 第 part 个声部是否开着。 */
    public boolean enabled(int part) {
        return part < 0 || part >= enabled.length || enabled[part];
    }

    /** 乘到每个音音量上的系数：关着 = 0，否则 音量百分数 / 100。 */
    public float gain(int part) {
        return enabled(part) ? volumePercent(part) / (float) MAX_PERCENT : 0f;
    }

    /** 副本。 */
    public int[] volumes() {
        return Arrays.copyOf(volumes, size());
    }

    /** 副本（长度补到 {@link #size()}，补的是“开”）。 */
    public boolean[] enabledFlags() {
        boolean[] out = new boolean[size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = enabled(i);
        }
        return out;
    }

    /** 逐个声部比较（默认值补齐），所以 {@link #DEFAULT} 与“全是 100 %、开”的数组相等。 */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PartMix other)) {
            return false;
        }
        int n = Math.max(size(), other.size());
        for (int i = 0; i < n; i++) {
            if (volumePercent(i) != other.volumePercent(i) || enabled(i) != other.enabled(i)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = 1;
        for (int i = 0; i < size(); i++) {
            int e = volumePercent(i) * 2 + (enabled(i) ? 1 : 0);
            if (e != MAX_PERCENT * 2 + 1) {
                h = 31 * h + i * 977 + e;
            }
        }
        return h;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < size(); i++) {
            sb.append(i == 0 ? "" : " ").append(volumePercent(i)).append(enabled(i) ? "" : "x");
        }
        return sb.append(']').toString();
    }
}
