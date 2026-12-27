package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 附近音乐盒的播放线（决策 #42，与 Minecraft 无关）：从正在播放的声源里找出和编辑中的乐谱是同一首曲子的那个，
 * 算出它放到哪个 tick。
 */
public final class NearbyPlayhead {
    /**
     * 一个正在播放的声源。
     *
     * @param score       它在放的总谱；还没收到时为 null
     * @param seconds     乐曲位置（秒）；预备中为负数，循环时一直往上涨、不折回
     * @param loopSeconds 循环一遍的长度（秒）；≤ 0 = 不循环
     * @param played      实际在放的那一份：音乐盒调过速度时是改过速度表的总谱（{@code Speed.apply}，决策 #65），
     *                    seconds 和 loopSeconds 是照它的速度算的；没调速度时和 score 是同一份
     */
    public record Source(Score score, double seconds, double loopSeconds, Score played) {
        /** 没调过速度的声源。 */
        public Source(Score score, double seconds, double loopSeconds) {
            this(score, seconds, loopSeconds, score);
        }
    }

    /** 能算作"附近"的最远距离（格），与跟弹相同。 */
    public static final double RANGE = 16;
    private static final int CACHE_LIMIT = 16;

    /**
     * {@link Score#sameMusic} 要比较全部音符，不能每帧做：按对象记下结果。编辑中的乐谱没改动时是同一个对象，
     * 换了对象就清空。
     */
    private final Map<Score, Boolean> same = new IdentityHashMap<>();
    private Score lastOpen;

    /**
     * sources 里第一个与 open 是同一首曲子的声源此刻放到的 tick（夹在 [0, {@link Score#playEndTick}]）；
     * 没有这样的声源、或 open 为 null 时为 -1。
     */
    public float tick(Score open, List<Source> sources) {
        if (open == null || sources.isEmpty()) {
            return -1f;
        }
        if (open != lastOpen || same.size() > CACHE_LIMIT) {
            same.clear();
            lastOpen = open;
        }
        for (Source s : sources) {
            if (s.score() != null && same.computeIfAbsent(s.score(), open::sameMusic)) {
                double t = Math.max(0, s.seconds());
                if (s.loopSeconds() > 0) {
                    t %= s.loopSeconds();
                }
                // 认曲子看没改速度的原谱；秒数换成 tick 要照实际在放的速度（音符的 tick 不随速度变）
                double tick = (s.played() == null ? open : s.played()).tempo().tickAtSeconds(t);
                return (float) Math.max(0, Math.min(tick, open.playEndTick()));
            }
        }
        return -1f;
    }
}
