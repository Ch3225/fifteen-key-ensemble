package io.github.ch3225.fifteenkey.core.play;

/**
 * {@link CuePlayer} 的发声端：真正让音响起 / 松开的一方（游戏里是客户端的定位发声，测试里是记录器）。
 * 同一个 cueId 一定先 {@link #noteOn} 再 {@link #noteOff}，每个最多各一次（直到下一次 seek）。
 */
public interface NoteSink {
    /**
     * 起音。
     *
     * @param cueId      提示 id（{@link PlaybackPlan.Cue#id()}），松开时用它对应
     * @param part       声部下标
     * @param instrument 乐器编号
     * @param midi       MIDI 音高
     * @param velocity   力度 0..127
     */
    void noteOn(int cueId, int part, int instrument, int midi, int velocity);

    /** 松开 cueId 对应的音。 */
    void noteOff(int cueId);
}
