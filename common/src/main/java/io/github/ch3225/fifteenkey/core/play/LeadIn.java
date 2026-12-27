package io.github.ch3225.fifteenkey.core.play;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

/**
 * 自己从头开始播放时，第一个音之前空出来的那一段（决策 #66：两小节，原来是一小节）。
 * 用在合奏音乐盒自己开始（播放键、红石）和玩家自己放谱子跟弹；节拍器合奏的预备拍是另一回事，见 {@link ClickTrack}。
 *
 * <p>长度按总谱开头的拍号和速度算：{@value #MEASURES} 个整小节；有弱起时减去弱起，这样弱起正好落在它自己的拍位上。</p>
 */
public final class LeadIn {
    /** 空几个小节。 */
    public static final int MEASURES = 2;

    private LeadIn() {
    }

    /** 空出来的音乐长度（tick）。 */
    public static int musicTicks(Score score) {
        TimeSigMap ts = score.timeSigs();
        return MEASURES * ts.changeAtMeasure(0).measureTicks() - ts.pickupTicks();
    }

    /** 空出来的时间（秒，未取整）：这一段在乐曲开始之前，按开头的速度算。 */
    public static double seconds(Score score) {
        return musicTicks(score) * 60.0 / ((double) Score.PPQ * score.tempo().initialBpm100() / 100.0);
    }

    /** 服务端 tick 数 = round(秒数 × 20)，至少 1。 */
    public static int serverTicks(Score score) {
        return (int) Math.max(1, Math.round(seconds(score) * ClickTrack.TICKS_PER_SECOND));
    }
}
