package io.github.ch3225.fifteenkey.core.follow;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.util.List;

/**
 * 十五键界面跟弹的数据来源，由各 Minecraft 版本的 Screen 提供。每帧都会调用，实现必须便宜（只查内存，不解码）。
 * {@code key} 用来判断"还是不是同一份谱子"：同一份谱子（含版本）的 key 不变，换了谱子或谱子被改过就不同。
 */
public interface FollowHost {
    /**
     * 附近正在播放的合奏音乐盒。
     *
     * @param key         同一份谱子、同一个速度的 key 不变；调过速度的和没调的要不同（跟弹按 key 缓存算好的提示）
     * @param score       正在播放的总谱，调过速度的是改过速度表的那一份（{@code Speed.apply}）；null = 客户端还没收到
     * @param seconds     现在的乐曲位置（秒）。负数 = 前面的空小节，还没到第一个音；循环播放时不折回
     * @param loopSeconds 循环一遍的长度（秒）；0 = 不循环
     * @param slowed      这只音乐盒被调得比原速慢（决策 #65：跟着弹全中也不给“一音不差”和幸运）
     */
    record Box(String key, String title, Score score, double seconds, double loopSeconds, boolean slowed) {
        /** 原速（或调快）的音乐盒。 */
        public Box(String key, String title, Score score, double seconds, double loopSeconds) {
            this(key, title, score, seconds, loopSeconds, false);
        }
    }

    /** {@link #keyAtTempo} 在曲子的 key 后面接上速度时用的记号。 */
    String TEMPO_MARK = "@tempo=";

    /**
     * 调过速度的音乐盒的 key（决策 #65）：曲子的 key 后面接上速度（{@code tempo} = 开头的 BPM，0 = 原速，原速不接）。
     * 同一首曲子换了速度，时间全变了，是另一个来源；但选好的声部是按曲子记的（{@link #pieceOf}），换速度不用重选。
     */
    static String keyAtTempo(String pieceKey, int tempo) {
        return tempo <= 0 ? pieceKey : pieceKey + TEMPO_MARK + tempo;
    }

    /** {@link #keyAtTempo} 的反面：去掉速度，剩下曲子的 key。 */
    static String pieceOf(String key) {
        int at = key == null ? -1 : key.lastIndexOf(TEMPO_MARK);
        return at < 0 ? key : key.substring(0, at);
    }

    /** 副手拿着的总谱。score = null 表示正在向服务端取；failed = 取不到或读不出来。 */
    record Hand(String key, String title, Score score, boolean failed) {
    }

    /**
     * 附近别的玩家弹的一个音。
     *
     * @param player 认人用的（不变）；name 给人看
     * @param key    按键编号
     */
    record Played(String player, String name, int key) {
    }

    /** 能听到的范围内正在播放的合奏音乐盒，近的在前；几个盒子放同一首曲子时只给最近的那个。没有 = 空列表。 */
    List<Box> boxes();

    /** 副手拿着的总谱；没有 = null。第一次问到某一份时开始向服务端取。 */
    Hand hand();

    /** 上次问过之后，附近别的玩家弹了哪些音。 */
    List<Played> playedByOthers();

    /** 这个界面用的是哪件乐器（Music Maker 乐器编号）；认不出 = -1。用来默认选中同乐器的声部。 */
    int instrument();

    /** 跟着的声部弹完了一遍：把结算交出去（成就和奖励由服务端发）。默认什么都不做。 */
    default void followResult(FollowSession.Result result) {
    }

    /**
     * 一遍弹完、成绩够了：放这一档的音效（只有自己听得到，决策 #71）。默认什么都不做。
     *
     * @param tier  1 = 中了八成，2 = 九成五，3 = 全中（同 {@link FollowRewards#luckLevel}）
     * @param pitch 播放的音高倍数（1 = 原样），见 {@link FollowRewards#finalePitch}
     */
    default void finaleSound(int tier, float pitch) {
    }
}
