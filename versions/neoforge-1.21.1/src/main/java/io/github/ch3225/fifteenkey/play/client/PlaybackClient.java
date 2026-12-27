package io.github.ch3225.fifteenkey.play.client;

import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.play.CuePlayer;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.core.play.PlaybackPlan;
import io.github.ch3225.fifteenkey.core.play.Speed;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.stage.StageNotes;
import io.github.ch3225.fifteenkey.editor.ScorePayload;
import io.github.ch3225.fifteenkey.play.PlaybackNetwork;
import io.github.ch3225.fifteenkey.play.PlaybackSource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 客户端播放管理（仅客户端，全部在客户端主线程）。事件由平台层只在客户端订阅后调进来；
 * 网络消息由 {@link PlaybackNetwork} 在客户端主线程上转进来。
 *
 * <ul>
 *   <li>{@code PlayStart}：维度与当前世界相同、种类是方块或实体时，建一个声源（同一声源已有播放时先松开旧的）。
 *       实体声源每帧先找到实体、把发声位置放到它当前的位置再推进，所以每个音在起音那一刻的实体位置响；
 *       实体不在客户端世界里（离开跟踪范围、被移除）超过 1 秒就松开并删除，重新进入跟踪范围时服务端补发 {@code PlayStart}。
 *       总谱按 id + 版本找本地缓存（最近 {@value #CACHE_SIZE} 份），没有就发 {@code ScoreRequest}（同一份 5 秒内不重发），
 *       收齐分片后立即在“现在应在的位置”开始。</li>
 *   <li>时钟：收到 {@code PlayStart} 时乐曲位置 = elapsedTicks / 20 秒（带预备的开始为负数：位置从负数走到 0 时才起奏，
 *       中途收到的也一样），之后每帧加上本地单调时钟（{@link System#nanoTime()}）
 *       走过的时间，所以不按游戏 tick 取整；游戏暂停（{@code Minecraft.isPaused()}，单人游戏时内置服务端也停）时不走。
 *       等总谱期间时钟照走。</li>
 *   <li>每帧（{@link TickEvent.RenderTickEvent} START，另在 {@link TickEvent.ClientTickEvent} END 也走一次，没有画面时也不停）
 *       {@code CuePlayer.advance(位置)}，起音 / 松开交给 {@link PositionedNotes}（方块中心）。
 *       一帧里位置跳了超过 {@value #CATCH_UP_SECONDS} 秒（卡顿）时不补发这段时间的音：松开所有音、跳到当前位置。</li>
 *   <li>播完（位置到全曲长度）、{@code PlayStop}、声源所在区块在客户端卸载（{@link ChunkEvent.Unload}，另每帧查
 *       区块缓存的 {@code hasChunk}：传送时旧区块被直接丢弃、不发卸载事件）、离开世界 / 换维度时松开全部并删除声源。
 *       区块重新进入跟踪范围时服务端会补发 {@code PlayStart}，从当时的进度接着播。</li>
 * </ul>
 */
public final class PlaybackClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int CACHE_SIZE = 16;
    static final double CATCH_UP_SECONDS = 0.5;
    private static final long REQUEST_RETRY_NANOS = 5_000_000_000L;
    private static final long CHUNK_GRACE_NANOS = 1_000_000_000L;

    /** 一个正在播放（或在等总谱）的声源。 */
    private static final class Active {
        final PlaybackSource source;
        final String scoreKey;
        final int[] instruments;
        final PositionedNotes sink;
        final long createdNanos;
        /** 收到 PlayStart 时的乐曲位置（秒）。 */
        final double startPosition;
        double position;
        long lastNanos;
        CuePlayer player;
        /** 播放速度：开头的 BPM，0 = 谱子自己的速度（服务端规整过的）。 */
        final int tempo;
        /** 正在放的总谱（和 player 一起有；改过速度时是改过速度表的那一份）；此刻在响什么。 */
        Score score;
        final StageNotes stage;
        /** 循环一遍的长度（服务端 tick，与服务端同一个整数）；0 = 不循环。循环时 position 不折回，由 CuePlayer 按遍调度。 */
        long loopTicks;

        Active(PlaybackSource source, String scoreKey, int[] instruments, double position, long loopTicks, long now,
               PartMix mix, int tempo) {
            this.source = source;
            this.tempo = tempo;
            this.scoreKey = scoreKey;
            this.instruments = instruments;
            this.loopTicks = loopTicks;
            this.stage = new StageNotes(instruments.length);
            if (source.isBlock()) {
                BlockPos p = source.blockPos();
                this.sink = new PositionedNotes(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, stage);
            } else {
                this.sink = new PositionedNotes(0, 0, 0, stage); // 实体声源：每帧 locate 时放到实体身上
            }
            this.sink.setMix(mix);
            this.startPosition = position;
            this.position = position;
            this.lastNanos = now;
            this.createdNanos = now;
        }

        /**
         * 把发声位置放到声源上。方块声源固定，总是 true；实体声源找客户端世界里的这个实体，
         * 放到它身体中部（当前位置），找不到时 false（还没到 / 已离开跟踪范围 / 已移除）。
         */
        boolean locate(Minecraft mc) {
            if (!source.isEntity()) {
                return true;
            }
            Entity e = mc.level == null ? null : mc.level.getEntity(source.entityId());
            if (e == null || e.isRemoved()) {
                return false;
            }
            sink.moveTo(e.getX(), e.getY(0.5), e.getZ());
            return true;
        }

        /**
         * 拿到总谱后开始：从收到 PlayStart 时的位置起（不早于现在 − {@value #CATCH_UP_SECONDS} 秒），
         * 等总谱期间本该起音的音立刻补发（晚了等待的那点时间），而不是丢掉——否则第一次播放一份客户端还没缓存的
         * 总谱时，开头的音（起音 = 0 秒）总是听不到。等得太久时与卡顿相同，最多补 {@value #CATCH_UP_SECONDS} 秒。
         * 实体声源此刻找不到实体时只定位、不发声（之后的帧里补发，规则同上）。
         *
         * @param score 原谱；这里套上播放速度，之后都照改过速度的那一份算
         */
        void begin(Score score) {
            Score played = Speed.apply(score, tempo);
            PlaybackPlan plan = PlaybackPlan.of(played, instruments);
            player = new CuePlayer(plan);
            this.score = played;
            stage.setScore(played, instruments);
            if (loopTicks > 0) {
                // 服务端的一遍长度 = 全曲长度向上取整到 tick，不会短于本地算出的全曲长度；网络给的值不可信，仍保证不短于它
                player.setLoop(Math.max(loopTicks / 20.0, plan.durationSeconds()));
            }
            player.seek(Math.min(position, Math.max(startPosition, position - CATCH_UP_SECONDS)));
            if (locate(Minecraft.getInstance())) {
                advance();
            }
        }

        /** 发声走到现在的位置。 */
        void advance() {
            stage.setTick(tick());
            player.advance(position, sink);
        }

        /**
         * 播放中改循环设置（{@code PlayLoop}），不打断正在响的音：自己的时钟折回当前这一遍之内，再换新的循环长度
         * （0 = 不循环，把当前这一遍放完）。服务端同样折回自己的进度，所以两边仍然对齐。
         */
        void changeLoop(long newLoopTicks) {
            if (newLoopTicks == loopTicks) {
                return;
            }
            double oldLoop = loopTicks / 20.0;
            if (player != null) {
                position -= player.pass() * player.loopSeconds();
                player.rebaseLoop(newLoopTicks > 0 ? Math.max(newLoopTicks / 20.0, player.plan().durationSeconds()) : 0);
            } else if (oldLoop > 0 && position >= 0) {
                position -= Math.floor(position / oldLoop) * oldLoop;
            }
            loopTicks = newLoopTicks;
        }

        /** 放到第几小节（从 0 起；循环时是这一遍里的）。拿到总谱之后才能问。 */
        int measure() {
            return Math.max(0, score.timeSigs().measureAt(tick()));
        }

        /** 放到哪个 tick（不早于 0；循环时是这一遍里的）。拿到总谱之后才能问。 */
        private int tick() {
            double loop = player.loopSeconds();
            double t = Math.max(0, position);
            return Math.max(0, (int) score.tempo().tickAtSeconds(loop > 0 ? t % loop : t));
        }

        void release() {
            if (player != null) {
                player.stop(sink);
            }
            sink.releaseAll();
        }
    }

    private static final Map<PlaybackSource, Active> ACTIVE = new LinkedHashMap<>();
    private static final Map<String, Score> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Score> eldest) {
            return size() > CACHE_SIZE;
        }
    };
    /** 已发出的请求：key → 发出时间。 */
    private static final Map<String, Long> REQUESTED = new HashMap<>();
    private static final ChunkedTransfer.Receiver<PlaybackNetwork.ScoreData> RECEIVER = new ChunkedTransfer.Receiver<>();

    /** 收到了但解不开的总谱：不再向服务端要。 */
    private static final Set<String> UNDECODABLE = new HashSet<>();

    private PlaybackClient() {
    }

    private static String key(UUID id, int version) {
        return id + "/" + version;
    }

    // ======================= 只读访问（十五键界面跟弹） =======================

    /**
     * 一个正在播放的方块声源。seconds / loopSeconds 见 {@code FollowHost.Box}（照 played 的速度算的）。
     *
     * @param score  没改过速度的原谱（认是不是同一首曲子用）；null = 还没收到
     * @param tempo  播放速度：开头的 BPM，0 = 谱子自己的速度
     * @param played 实际在放的那一份（改过速度表的总谱；原速时就是原谱）；null = 还没开始发声
     */
    public record BlockSource(BlockPos pos, String scoreKey, Score score, double seconds, double loopSeconds,
                              int tempo, Score played) {
    }

    /** 当前世界里正在播放、离 (x,y,z) 不超过 range（按方块中心）、方块满足 filter 的方块声源，近的在前。 */
    public static List<BlockSource> blockSources(double x, double y, double z, double range, Predicate<BlockPos> filter) {
        Minecraft mc = Minecraft.getInstance();
        if (ACTIVE.isEmpty() || mc.level == null) {
            return List.of();
        }
        List<BlockSource> out = new ArrayList<>();
        for (Active a : ACTIVE.values()) {
            if (!a.source.isBlock() || !a.source.dimension().equals(mc.level.dimension())) {
                continue;
            }
            BlockPos p = a.source.blockPos();
            if (p.distToCenterSqr(x, y, z) <= range * range && filter.test(p)) {
                double loop = a.player != null ? a.player.loopSeconds() : a.loopTicks / 20.0;
                out.add(new BlockSource(p, a.scoreKey, CACHE.get(a.scoreKey), a.position, loop, a.tempo, a.score));
            }
        }
        out.sort(Comparator.comparingDouble(s -> s.pos().distToCenterSqr(x, y, z)));
        return out;
    }

    /** 一个方块声源此刻的样子（音乐盒的动画用）：在响什么、放到第几小节。 */
    public record Stage(StageNotes notes, int measure) {
    }

    /** 这个位置的方块声源正在放什么；没在放、总谱还没收到时 null。 */
    public static Stage stageAt(Level level, BlockPos pos) {
        if (ACTIVE.isEmpty()) {
            return null;
        }
        Active a = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return a == null || a.player == null ? null : new Stage(a.stage, a.measure());
    }

    /** 缓存和请求用的键（id + 版本）。 */
    public static String scoreKey(UUID id, int version) {
        return key(id, version);
    }

    /** 缓存里的总谱；没有时 null。 */
    public static Score cachedScore(String scoreKey) {
        return CACHE.get(scoreKey);
    }

    /** 这份总谱收到过但解不开。 */
    public static boolean isUndecodable(String scoreKey) {
        return UNDECODABLE.contains(scoreKey);
    }

    /** 缓存里没有就向服务端要（同一份 5 秒内不重发，解不开的不再要）。可以每帧调用。 */
    public static void requestScore(UUID id, int version, String scoreKey) {
        if (CACHE.containsKey(scoreKey) || UNDECODABLE.contains(scoreKey)) {
            return;
        }
        long now = System.nanoTime();
        Long sent = REQUESTED.get(scoreKey);
        if (sent == null || now - sent > REQUEST_RETRY_NANOS) {
            REQUESTED.put(scoreKey, now);
            PlaybackNetwork.sendRequest(id, version);
        }
    }

    // ======================= 网络 =======================

    public static void onPlayStart(PlaybackNetwork.PlayStart msg) {
        Minecraft mc = Minecraft.getInstance();
        PlaybackSource src = msg.source();
        if (mc.level == null || !(src.isBlock() || src.isEntity()) || !mc.level.dimension().equals(src.dimension())) {
            return;
        }
        Active old = ACTIVE.remove(src);
        if (old != null) {
            old.release();
        }
        long now = System.nanoTime();
        String k = key(msg.scoreId(), msg.version());
        // 进度可以是负数（带预备的开始：还没到起奏时刻）：时钟照样从这里走，走到 0 时第一个音起音
        Active a = new Active(src, k, msg.instrumentOfPart(), msg.elapsedTicks() / 20.0, msg.loopTicks(), now, msg.mix(),
                msg.tempo());
        ACTIVE.put(src, a);
        Score score = CACHE.get(k);
        if (score != null) {
            a.begin(score);
            return;
        }
        requestScore(msg.scoreId(), msg.version(), k);
    }

    public static void onPlayLoop(PlaybackNetwork.PlayLoop msg) {
        Active a = ACTIVE.get(msg.source());
        if (a != null) {
            a.changeLoop(msg.loopTicks());
        }
    }

    /** 播放中改各声部音量 / 开关：从下一个音起生效，关掉的声部正在响的音立刻松开。 */
    public static void onPlayMix(PlaybackNetwork.PlayMix msg) {
        Active a = ACTIVE.get(msg.source());
        if (a != null) {
            a.sink.setMix(msg.mix());
        }
    }

    public static void onPlayStop(PlaybackNetwork.PlayStop msg) {
        Active a = ACTIVE.remove(msg.source());
        if (a != null) {
            a.release();
        }
    }

    public static void onScoreData(PlaybackNetwork.ScoreData msg) {
        ChunkedTransfer.Completed<PlaybackNetwork.ScoreData> done =
                RECEIVER.accept(msg, msg.chunk(), System.currentTimeMillis());
        if (done == null) {
            return;
        }
        PlaybackNetwork.ScoreData head = done.meta();
        String k = key(head.scoreId(), head.version());
        REQUESTED.remove(k);
        Score score;
        try {
            score = ScorePayload.decode(done.data());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Cannot decode the playback score {} sent by the server: {}", k, e.getMessage());
            UNDECODABLE.add(k);
            return;
        }
        CACHE.put(k, score);
        long now = System.nanoTime();
        boolean paused = Minecraft.getInstance().isPaused();
        for (Active a : ACTIVE.values()) {
            if (a.player == null && a.scoreKey.equals(k)) {
                tickClock(a, now, paused);
                a.begin(score);
            }
        }
    }

    // ======================= 每帧 =======================

    private static void tickClock(Active a, long now, boolean paused) {
        if (!paused) {
            a.position += (now - a.lastNanos) / 1e9;
        }
        a.lastNanos = now;
    }

    public static void update() {
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        boolean paused = mc.isPaused();
        Iterator<Active> it = ACTIVE.values().iterator();
        while (it.hasNext()) {
            Active a = it.next();
            // 声源区块已不在客户端（走远 / 传送）：松开并删除。传送时客户端换视野中心会直接丢掉旧区块、
            // 不一定发 ChunkEvent.Unload，所以每帧查一次；刚收到 PlayStart 的 1 秒内不查（区块数据可能稍后才到）。
            // 注意要问区块缓存：ClientLevel.hasChunk 在 1.20.1 里永远返回 true，查它等于没查。
            ChunkPos c = a.source.chunk();
            if (c != null && now - a.createdNanos > CHUNK_GRACE_NANOS
                    && (mc.level == null || !mc.level.getChunkSource().hasChunk(c.x, c.z))) {
                a.release();
                it.remove();
                continue;
            }
            // 实体声源：实体不在客户端世界里（离开跟踪范围、被移除）就松开并删除；刚收到 PlayStart 的 1 秒内只等待。
            // 找到时把发声位置放到实体当前的位置，这一帧起音的音就在这里响。
            boolean located = a.locate(mc);
            if (!located && a.source.isEntity() && now - a.createdNanos > CHUNK_GRACE_NANOS) {
                a.release();
                it.remove();
                continue;
            }
            tickClock(a, now, paused);
            if (a.player == null || !located) {
                continue;
            }
            if (a.position - a.player.position() > CATCH_UP_SECONDS) {
                a.player.stop(a.sink);
                a.player.seek(a.position);
            }
            a.advance();
            if (a.player.isFinished(a.position)) {
                a.release();
                it.remove();
            }
        }
    }

    private static void stopAll() {
        for (Active a : ACTIVE.values()) {
            a.release();
        }
        ACTIVE.clear();
    }

    // ======================= 事件（由平台层调用；每帧和每个客户端 tick 结束时调 update） =======================

    public static void onChunkUnload(ChunkPos c) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        List<PlaybackSource> gone = new ArrayList<>();
        for (Active a : ACTIVE.values()) {
            if (c.equals(a.source.chunk())) {
                gone.add(a.source);
            }
        }
        for (PlaybackSource s : gone) {
            ACTIVE.remove(s).release();
        }
    }

    public static void onLevelUnload() {
        stopAll();
    }

    public static void onLoggingOut() {
        stopAll();
        CACHE.clear();
        REQUESTED.clear();
        UNDECODABLE.clear();
        RECEIVER.reset();
    }

    // ======================= 诊断（自检用） =======================

    /** 声源数、在等总谱的数、正在响的音数、缓存份数。 */
    public static String debugInfo() {
        int waiting = 0, sounding = 0;
        for (Active a : ACTIVE.values()) {
            if (a.player == null) {
                waiting++;
            }
            sounding += a.sink.sounding();
        }
        return "sources=" + ACTIVE.size() + " waiting=" + waiting + " sounding=" + sounding + " cached=" + CACHE.size();
    }

    /** 某个方块声源当前的乐曲位置（秒）；没有时 −1。 */
    public static double positionAt(PlaybackSource source) {
        Active a = ACTIVE.get(source);
        return a == null ? -1 : a.position;
    }

    /** 某个声源在客户端的循环长度（服务端 tick；0 = 不循环；没有这个声源时 −1）。自检用。 */
    public static long loopTicksAt(PlaybackSource source) {
        Active a = ACTIVE.get(source);
        return a == null ? -1 : a.loopTicks;
    }

    /** 某个声源在客户端当前的混音设置（没有这个声源时 null）。自检用。 */
    public static PartMix mixAt(PlaybackSource source) {
        Active a = ACTIVE.get(source);
        return a == null ? null : a.sink.mix();
    }

    /** 某个声源在客户端当前是第几遍（没有播放器 / 没有声源时 −1）。自检用。 */
    public static long passAt(PlaybackSource source) {
        Active a = ACTIVE.get(source);
        return a == null || a.player == null ? -1 : a.player.pass();
    }

    /** 某个方块声源是否已经拿到总谱、在发声。 */
    public static boolean isPlaying(PlaybackSource source) {
        Active a = ACTIVE.get(source);
        return a != null && a.player != null;
    }
}
