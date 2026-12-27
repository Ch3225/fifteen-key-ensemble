package io.github.ch3225.fifteenkey.core.play;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

/**
 * 一份总谱的每小节从第几个服务端 tick（1/20 秒）开始：音乐盒按小节显示进度、按小节跳转用。
 * 开头取整时往前取，跳过去时小节的第一个音不会漏掉。
 */
public final class MeasureTicks {
    private final long[] starts;
    private final boolean pickup;

    public MeasureTicks(Score score) {
        TimeSigMap ts = score.timeSigs();
        starts = new long[ts.measureAt(Math.max(0, score.playEndTick() - 1)) + 1];
        for (int m = 0; m < starts.length; m++) {
            starts[m] = (long) Math.floor(score.tempo().secondsAt(ts.measureStartTick(m)) * 20 + 1e-6);
        }
        pickup = ts.hasPickup();
    }

    /** 小节数，弱起小节也算。 */
    public int count() {
        return starts.length;
    }

    /** 第一小节是弱起：和编辑器一样叫第 0 小节。 */
    public boolean hasPickup() {
        return pickup;
    }

    /** 第 measure 小节（从 0 起）的开头。 */
    public long start(int measure) {
        return starts[measure];
    }

    /** ticks 在第几小节（从 0 起）；开头之前（空小节）算第一小节，结尾之后算最后一小节。 */
    public int at(long ticks) {
        int m = 0;
        while (m + 1 < starts.length && starts[m + 1] <= ticks) {
            m++;
        }
        return m;
    }
}
