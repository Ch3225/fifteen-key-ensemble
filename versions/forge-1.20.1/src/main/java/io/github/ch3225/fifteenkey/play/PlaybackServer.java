package io.github.ch3225.fifteenkey.play;

import net.minecraft.world.entity.player.Player;
import io.github.ch3225.fifteenkey.platform.Platform;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.play.LoopMath;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.core.play.PlaybackPlan;
import io.github.ch3225.fifteenkey.core.play.Speed;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.ScorePayload;
import io.github.ch3225.fifteenkey.handplay.HandPlay;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 服务端播放管理：音乐盒（方块声源）和手持演奏（实体声源）用的 API。只在服务端线程调用。
 *
 * <p>服务端只管“开始 / 停止”和时间基准，不发音符：开始时给正在跟踪该区块的玩家发 {@code PlayStart}
 * （带“已经播了几个 tick”），之后进入跟踪范围的玩家（开始看到区块事件）也会收到带当前进度的 {@code PlayStart}；
 * 停止时发 {@code PlayStop}。真正发声在客户端（{@code PlaybackClient}）。</p>
 *
 * <p>时间：每个服务端 tick（tick 结束时）给每个播放 +1；
 * 到了 {@code ceil(计划长度秒 × 20)} 个 tick 就算播完：移除、发 {@code PlayStop}、调用完成回调。
 * 完全不依赖客户端。单人游戏暂停时内置服务端不 tick，所以播放进度也停住。</p>
 *
 * <p>什么时候结束、会不会调用回调：
 * <ul>
 *   <li>自然播完：调用 onComplete（在服务端 tick 里；回调里可以改方块状态，也可以再 {@code start} 下一首）。</li>
 *   <li>{@link #stop}、同一位置再 {@code start}（顶替）、维度卸载、服务器停止：不调用回调。</li>
 *   <li>该区块在服务端卸载（玩家都走远了）时播放<b>照常计时</b>：走回来的玩家从当时的进度接着听；
 *       期间播完也照样调用回调，所以回调里要先查 {@code level.isLoaded(pos)}（没加载就别改方块，否则会把区块加载回来）。
 *       方块被破坏 / 方块实体移除时由方块自己调用 {@link #stop}。</li>
 * </ul>
 * 所以方块应以 {@link #isPlaying} 为准，而不是自己记“正在播放”。</p>
 *
 * <p>给谱规则（{@code ScoreRequest}）：只给“正在播放的”（任一播放用的 id + 版本）、“登记为临时总谱的”（{@link #registerTransient}）
 * 或“要的玩家此刻拿在手里的”总谱，版本必须相同；任意的存储 id 不给。同一玩家对同一份总谱 2 秒内的重复请求忽略。</p>
 */
public final class PlaybackServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 临时总谱最多记几份（最近用过的优先保留；正在播放的不受影响，播放自己持有总谱）。 */
    private static final int TRANSIENT_LIMIT = 64;
    /** 编码好的总谱字节缓存份数。 */
    private static final int BYTES_LIMIT = 8;
    /** 同一玩家对同一份总谱重复请求的最短间隔。 */
    private static final long REQUEST_INTERVAL_MS = 2000;

    /** 一次播放。 */
    private static final class Playback {
        final PlaybackSource source;
        final ServerLevel level;
        final UUID scoreId;
        final int version;
        /** 没改过速度的原谱：客户端按 id / 版本取的就是它。 */
        final Score score;
        /** 播放速度：开头的 BPM，0 = 原速（规整过）；played = 套上速度的总谱，算时间都用它。 */
        final int tempo;
        final Score played;
        final int[] instruments;
        final long durationTicks;
        final @Nullable Runnable onComplete;
        /** 实体声源的实体（方块声源为 null）。 */
        final @Nullable Entity entity;
        /** 这次播放的编号（每次开始 +1，服务器运行期间不重复）：调用方用它认出“还是我开始的那一次”。 */
        final long serial = ++lastSerial;
        /** 已播的服务端 tick；带预备的开始时从负数起（到 0 才真正从乐曲开头起奏），中途加入时从正数起。 */
        long ticks;
        /** 循环时一遍的长度（= durationTicks），不循环为 0。循环时 ticks 不折回、不会“播完”；见 {@link #setLoop}。 */
        long loopTicks;
        /** 各声部的音量 / 开关（播放中可以用 {@link #setMix} 改）。 */
        PartMix mix;

        Playback(PlaybackSource source, ServerLevel level, @Nullable Entity entity, UUID scoreId, Score score,
                 int[] instruments, @Nullable Runnable onComplete, long startTicks, boolean loop, PartMix mix,
                 int tempo) {
            this.mix = mix == null ? PartMix.DEFAULT : mix;
            this.ticks = startTicks;
            this.source = source;
            this.level = level;
            this.entity = entity;
            this.scoreId = scoreId;
            this.version = score.meta().version();
            this.score = score;
            this.tempo = Speed.normalize(score, tempo);
            this.played = Speed.apply(score, tempo);
            this.instruments = instruments;
            this.onComplete = onComplete;
            this.durationTicks = durationTicks(played);
            this.loopTicks = loop ? durationTicks : 0;
        }

        PlaybackNetwork.PlayStart startMessage() {
            return new PlaybackNetwork.PlayStart(source, scoreId, version, instruments.clone(), ticks, loopTicks, mix, tempo);
        }
    }

    private static final Map<PlaybackSource, Playback> ACTIVE = new LinkedHashMap<>();
    private static long lastSerial;
    private static final Map<UUID, Score> TRANSIENT = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Score> eldest) {
            return size() > TRANSIENT_LIMIT;
        }
    };
    private static final Map<String, byte[]> BYTES = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > BYTES_LIMIT;
        }
    };
    /** 每个玩家最近一次请求：key + 时间。 */
    private static final Map<UUID, Object[]> LAST_REQUEST = new HashMap<>();

    private PlaybackServer() {
    }

    /** 在 mod 构造器里调用（两端；只注册服务端相关的事件处理）。 */
    public static void registerEvents() {
        Platform.onServerTickEnd(PlaybackServer::onServerTick);
        Platform.onChunkWatch(PlaybackServer::onChunkWatch);
        Platform.onStartTracking(PlaybackServer::onStartTracking);
        Platform.onLevelUnload(PlaybackServer::onLevelUnload);
        Platform.onServerStopped(PlaybackServer::onServerStopped);
        Platform.onPlayerLoggedOut(PlaybackServer::onLoggedOut);
    }

    // ======================= API =======================

    /**
     * 在方块位置开始播放一份总谱（存储里的，或已登记的临时总谱）。同一位置已在播放时先停掉旧的（不调用旧的回调）。
     *
     * @param level            方块所在维度
     * @param pos              方块位置（声音在方块中心）
     * @param scoreId          总谱 id：先找临时总谱（{@link #registerTransient}），再找存储（{@link ScoreStorage}）
     * @param instrumentOfPart 第 i 个声部用的乐器编号（Music Maker 乐器表下标）；-1 = 这个声部不演奏；比声部表短 = 其余不演奏
     * @param onComplete       自然播完时调用（可为 null）；停止 / 顶替 / 卸载时不调用
     * @return 是否开始了（找不到这份总谱时 false）
     */
    public static boolean start(ServerLevel level, BlockPos pos, UUID scoreId, int[] instrumentOfPart,
                                @Nullable Runnable onComplete) {
        return start(level, pos, scoreId, instrumentOfPart, onComplete, 0);
    }

    /**
     * 同 {@link #start(ServerLevel, BlockPos, UUID, int[], Runnable)}，但从指定进度开始（节拍器用）：
     * <ul>
     *   <li>startTicks &lt; 0：<b>将来开始</b>——再过 −startTicks 个服务端 tick 才从乐曲开头起奏。客户端收到的进度是负数，
     *       等到 0 再开始（时钟锚定与平常相同）；预备期间开始跟踪的玩家同样收到负的进度。完成时刻 = 预备 + 全曲长度。
     *       预备期间 {@link #stop} 就是取消。</li>
     *   <li>startTicks &gt; 0：<b>从当前位置加入</b>——当作已经播了 startTicks 个 tick（迟到的人从这里接着进来）。</li>
     * </ul>
     */
    public static boolean start(ServerLevel level, BlockPos pos, UUID scoreId, int[] instrumentOfPart,
                                @Nullable Runnable onComplete, long startTicks) {
        return start(level, pos, scoreId, instrumentOfPart, onComplete, startTicks, false);
    }

    /**
     * 同上，另可<b>循环</b>（单曲循环，音乐盒用）：{@code loop = true} 时这次播放没有“播完”——不调用完成回调、不自己结束，
     * 到了全曲长度就从头再来（一遍的长度 = {@link #durationTicks(ServerLevel, BlockPos)}，客户端用同一个整数，所以重新起奏对所有客户端是同一时刻）；
     * 只能靠 {@link #stop} / {@link #pause} 结束。{@code startTicks} 可以超过一遍的长度（落在对应那一遍里），也可以是负数（预备期，之后照常循环）。
     */
    public static boolean start(ServerLevel level, BlockPos pos, UUID scoreId, int[] instrumentOfPart,
                                @Nullable Runnable onComplete, long startTicks, boolean loop) {
        return start(level, pos, scoreId, instrumentOfPart, onComplete, startTicks, loop, PartMix.DEFAULT);
    }

    /**
     * 同上，另带各声部的音量 / 开关（合奏音乐盒用；见 {@link PartMix}）。开关关着的声部客户端什么都不发，
     * 音量乘到每个音上。播放中用 {@link #setMix} 改。
     */
    public static boolean start(ServerLevel level, BlockPos pos, UUID scoreId, int[] instrumentOfPart,
                                @Nullable Runnable onComplete, long startTicks, boolean loop, PartMix mix) {
        return start(level, pos, scoreId, instrumentOfPart, onComplete, startTicks, loop, mix, 0);
    }

    /**
     * 同上，另带播放速度（合奏音乐盒用；开头的 BPM，0 = 谱子自己的速度，见 {@link Speed}）。
     * startTicks 仍是服务端 tick；一遍的长度照改过速度的总谱算。
     */
    public static boolean start(ServerLevel level, BlockPos pos, UUID scoreId, int[] instrumentOfPart,
                                @Nullable Runnable onComplete, long startTicks, boolean loop, PartMix mix, int tempo) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(scoreId, "scoreId");
        Score score = findScore(level, scoreId);
        if (score == null) {
            LOGGER.warn("Cannot start playback at {}: score {} not found", pos, scoreId);
            return false;
        }
        begin(new Playback(PlaybackSource.block(level.dimension(), pos.immutable()), level, null, scoreId, score,
                sanitize(instrumentOfPart), onComplete, startTicks, loop, mix, tempo));
        return true;
    }

    /**
     * 播放中改变各声部的音量 / 开关（不打断声音）：通知客户端（{@code PlayMix}），之后的音用新值，关掉的声部立刻松开。
     * 之后才开始跟踪该区块的玩家收到的 PlayStart 也带着最新值。没在播放时返回 false；设置没变也返回 true、什么都不发。
     */
    public static boolean setMix(ServerLevel level, BlockPos pos, PartMix mix) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        if (p == null) {
            return false;
        }
        PartMix next = mix == null ? PartMix.DEFAULT : mix;
        if (!p.mix.equals(next)) {
            p.mix = next;
            sendToAudience(p, new PlaybackNetwork.PlayMix(p.source, next));
        }
        return true;
    }

    /** 该位置正在播放的这次的混音设置（没在播放时 null）。自检 / 测试用。 */
    public static @Nullable PartMix mix(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p == null ? null : p.mix;
    }

    /**
     * 暂停：停掉该位置的播放（通知客户端松开所有音，不调用完成回调），返回暂停时在一遍之内的位置（服务端 tick，≥ 0；
     * 还在预备期时为 0）。之后用 {@code start(..., startTicks = 返回值, loop)} 从同一位置继续。没在播放时返回 −1。
     * 暂停那一刻正在响的音继续时不补发（引擎对“起音早于开始位置的音”一律不补发），下一个起音照常。
     */
    public static long pause(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.remove(PlaybackSource.block(level.dimension(), pos));
        if (p == null) {
            return -1;
        }
        sendStop(p);
        return Math.max(0, LoopMath.positionTicks(p.ticks, p.loopTicks));
    }

    /**
     * 播放中改变循环设置而不打断声音：{@code loop = true} 从现在起循环；{@code false} 把当前这一遍放完就算播完
     * （进度折回到这一遍之内，完成回调照常调用）。通知客户端（{@code PlayLoop}），客户端同样折回自己的时钟。
     * 没在播放时返回 false；设置没变也返回 true、什么都不发。
     */
    public static boolean setLoop(ServerLevel level, BlockPos pos, boolean loop) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        if (p == null) {
            return false;
        }
        if ((p.loopTicks > 0) == loop) {
            return true;
        }
        if (p.ticks >= 0) {
            p.ticks = LoopMath.positionTicks(p.ticks, p.loopTicks);
        }
        p.loopTicks = loop ? p.durationTicks : 0;
        sendToAudience(p, new PlaybackNetwork.PlayLoop(p.source, p.loopTicks));
        return true;
    }

    /** 该位置的播放是否在循环；没在播放时 false。 */
    public static boolean isLooping(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p != null && p.loopTicks > 0;
    }

    /** 该位置在一遍之内的位置（服务端 tick；循环时折回，预备期为负）；没在播放时 −1。 */
    public static long positionTicks(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p == null ? -1 : LoopMath.positionTicks(p.ticks, p.loopTicks);
    }

    /**
     * 以实体为声源开始播放（手持演奏：声源 = 玩家）。规则与方块版相同（找谱、顶替、回调），另外：
     * <ul>
     *   <li>开始 / 停止 / 播完的消息发给正在跟踪这个实体的玩家和实体自己（是玩家时）；
     *       之后开始跟踪它的玩家（开始跟踪实体事件）收到带当前进度的 {@code PlayStart}。</li>
     *   <li>实体被移除（死亡后重生、下线、被清除）或换了维度时，下一个服务端 tick 丢掉这次播放（发 {@code PlayStop}，不调用回调）。</li>
     *   <li>客户端每个音在起音那一刻按实体当时的位置发声。</li>
     * </ul>
     *
     * @return 是否开始了（找不到这份总谱、实体不在服务端世界里时 false）
     */
    public static boolean start(Entity entity, UUID scoreId, int[] instrumentOfPart, @Nullable Runnable onComplete) {
        return start(entity, scoreId, instrumentOfPart, onComplete, 0);
    }

    /** 实体声源、从指定进度开始（负 = 将来开始，正 = 从当前位置加入；见方块版）。 */
    public static boolean start(Entity entity, UUID scoreId, int[] instrumentOfPart, @Nullable Runnable onComplete,
                                long startTicks) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(scoreId, "scoreId");
        if (!(entity.level() instanceof ServerLevel level) || entity.isRemoved()) {
            return false;
        }
        Score score = findScore(level, scoreId);
        if (score == null) {
            LOGGER.warn("Cannot start playback on entity {}: score {} not found", entity.getId(), scoreId);
            return false;
        }
        begin(new Playback(entitySource(entity), level, entity, scoreId, score, sanitize(instrumentOfPart), onComplete,
                startTicks, false, PartMix.DEFAULT, 0));
        return true;
    }

    /** 该实体当前这次播放的编号；没有在播放时 −1（见 {@link #serial(ServerLevel, BlockPos)}）。 */
    public static long serial(Entity entity) {
        Playback p = ACTIVE.get(entitySource(entity));
        return p == null ? -1 : p.serial;
    }

    /** 该实体当前这次播放的总长（服务端 tick，不含预备）；没有在播放时 −1。 */
    public static long durationTicks(Entity entity) {
        Playback p = ACTIVE.get(entitySource(entity));
        return p == null ? -1 : p.durationTicks;
    }

    /** 停止该实体的播放。没有在播放时返回 false。不调用完成回调。 */
    public static boolean stop(Entity entity) {
        Playback p = ACTIVE.remove(entitySource(entity));
        if (p == null) {
            return false;
        }
        sendStop(p);
        return true;
    }

    /** 该实体是否正在播放。 */
    public static boolean isPlaying(Entity entity) {
        return ACTIVE.containsKey(entitySource(entity));
    }

    /** 该实体已经播了多少个服务端 tick；没有在播放时 −1。 */
    public static long elapsedTicks(Entity entity) {
        Playback p = ACTIVE.get(entitySource(entity));
        return p == null ? -1 : p.ticks;
    }

    /** 该实体正在播放的各声部乐器（副本，-1 = 不演奏）；没有在播放时 null。 */
    public static int[] instruments(Entity entity) {
        Playback p = ACTIVE.get(entitySource(entity));
        return p == null ? null : p.instruments.clone();
    }

    /** 实体的声源键。 */
    public static PlaybackSource entitySource(Entity entity) {
        return PlaybackSource.entity(entity.level().dimension(), entity.getId());
    }

    private static @Nullable Score findScore(ServerLevel level, UUID scoreId) {
        Score score = TRANSIENT.get(scoreId);
        return score != null ? score : ScoreStorage.get(level.getServer()).load(scoreId);
    }

    /**
     * 在方块位置播放一份内存里的总谱：先 {@link #registerTransient(Score)}（id 由内容决定），再按 id 开始。
     *
     * @return 这份总谱的 id
     */
    public static UUID start(ServerLevel level, BlockPos pos, Score score, int[] instrumentOfPart,
                             @Nullable Runnable onComplete) {
        UUID id = registerTransient(score);
        start(level, pos, id, instrumentOfPart, onComplete);
        return id;
    }

    /** 停止该位置的播放（通知客户端松开所有音）。没有在播放时返回 false。不调用完成回调。 */
    public static boolean stop(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.remove(PlaybackSource.block(level.dimension(), pos));
        if (p == null) {
            return false;
        }
        sendStop(p);
        return true;
    }

    /** 该位置是否正在播放。 */
    public static boolean isPlaying(ServerLevel level, BlockPos pos) {
        return ACTIVE.containsKey(PlaybackSource.block(level.dimension(), pos));
    }

    /**
     * 该位置已经播了多少个服务端 tick（带预备开始的、还在预备中的为负数）；没有在播放时 −1——
     * 所以“是否在播放”要用 {@link #isPlaying}，不要看它是不是 −1。
     */
    public static long elapsedTicks(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p == null ? -1 : p.ticks;
    }

    /**
     * 该位置当前这次播放的编号；没有在播放时 −1。每次开始（包括顶替）都换一个新编号，
     * 所以调用方记下开始时的编号，之后编号还相同 = 还是自己开始的那一次、没被停掉或顶替。
     */
    public static long serial(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p == null ? -1 : p.serial;
    }

    /** 该位置当前这次播放的总长（服务端 tick，不含预备）；没有在播放时 −1。 */
    public static long durationTicks(ServerLevel level, BlockPos pos) {
        Playback p = ACTIVE.get(PlaybackSource.block(level.dimension(), pos));
        return p == null ? -1 : p.durationTicks;
    }

    /** 正在进行的播放数。 */
    public static int activeCount() {
        return ACTIVE.size();
    }

    /**
     * 登记一份临时总谱（不写存档），id 由内容决定（压缩 NBT 字节的名字 UUID），同样的内容得到同样的 id，
     * 客户端可以按 id + 版本缓存。
     */
    public static UUID registerTransient(Score score) {
        byte[] bytes = ScorePayload.encode(score);
        UUID id = UUID.nameUUIDFromBytes(bytes);
        TRANSIENT.put(id, score);
        BYTES.put(bytesKey(id, score.meta().version()), bytes);
        return id;
    }

    /** 用指定 id 登记一份临时总谱（例如原版乐谱换算出的总谱，id 由乐谱 id + 版本决定）。 */
    public static void registerTransient(UUID id, Score score) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(score, "score");
        Score old = TRANSIENT.put(id, score);
        if (old != score) {
            BYTES.remove(bytesKey(id, score.meta().version()));
        }
    }

    /** 已登记的临时总谱（没有时 null）。 */
    public static @Nullable Score transientScore(UUID id) {
        return TRANSIENT.get(id);
    }

    /**
     * 给谱规则：这份总谱现在可以发给客户端吗？可以时返回它。
     * 正在播放（id 与版本都相同）或登记为临时总谱（版本相同）的才给；其余（包括存储里有、但没在播放的）返回 null。
     */
    public static @Nullable Score findServable(UUID id, int version) {
        for (Playback p : ACTIVE.values()) {
            if (p.scoreId.equals(id) && p.version == version) {
                return p.score;
            }
        }
        Score t = TRANSIENT.get(id);
        return t != null && t.meta().version() == version ? t : null;
    }

    /**
     * 给某个玩家的给谱规则：在 {@link #findServable(UUID, int)} 之外，<b>玩家自己正拿着</b>（主手或副手）的总谱也给
     * （十五键界面要按副手的总谱给提示）。要的版本必须是手里物品上记的版本；内容取存储里现在的那份。
     */
    public static @Nullable Score findServable(ServerPlayer player, UUID id, int version) {
        Score score = findServable(id, version);
        if (score != null) {
            return score;
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (id.equals(HandPlay.scoreIdOf(stack)) && stack.getTag().getInt(ScoreItem.KEY_VER) == version) {
                return ScoreStorage.get(player.server).load(id);
            }
        }
        return null;
    }

    // ======================= 内部 =======================

    /** 计划长度对应的服务端 tick 数（至少 1）。 */
    static long durationTicks(Score score) {
        return LoopMath.lengthTicks(PlaybackPlan.of(score, new int[0]).durationSeconds());
    }

    private static int[] sanitize(int[] ins) {
        if (ins == null) {
            return new int[0];
        }
        int n = Math.min(ins.length, PlaybackNetwork.MAX_PARTS);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = ins[i] < 0 ? -1 : ins[i];
        }
        return out;
    }

    private static void begin(Playback p) {
        Playback old = ACTIVE.remove(p.source);
        if (old != null) {
            LOGGER.debug("Playback at {} replaced", p.source);
        }
        ACTIVE.put(p.source, p);
        sendToAudience(p, p.startMessage());
        LOGGER.debug("Playback started at {}: score {} v{}, {} ticks", p.source, p.scoreId, p.version, p.durationTicks);
    }

    /**
     * 发给这次播放的听众：方块声源 = 正在跟踪该区块的玩家；实体声源 = 正在跟踪该实体的玩家 + 实体自己（是玩家时）。
     * 已被移除的实体不再有跟踪者，什么都不发（各客户端在实体消失时自己丢掉声源）。
     */
    private static void sendToAudience(Playback p, Object msg) {
        if (p.entity != null) {
            if (!p.entity.isRemoved()) {
                PlaybackNetwork.sendToTracking(p.entity, msg);
            }
            return;
        }
        // 不用按区块群发的现成接口：它会 getChunkAt（可能加载区块）；直接问 ChunkMap 谁在跟踪
        for (ServerPlayer sp : trackers(p)) {
            PlaybackNetwork.send(sp, msg);
        }
    }

    private static List<ServerPlayer> trackers(Playback p) {
        ChunkPos c = p.source.chunk();
        if (c == null) {
            return List.of();
        }
        return p.level.getChunkSource().chunkMap.getPlayers(c, false);
    }

    private static void sendStop(Playback p) {
        sendToAudience(p, new PlaybackNetwork.PlayStop(p.source));
    }

    private static String bytesKey(UUID id, int version) {
        return id + "/" + version;
    }

    /** 服务端线程：客户端要谱。 */
    static void onScoreRequest(ServerPlayer player, UUID id, int version) {
        String key = bytesKey(id, version);
        long now = System.currentTimeMillis();
        Object[] last = LAST_REQUEST.get(player.getUUID());
        if (last != null && last[0].equals(key) && now - (Long) last[1] < REQUEST_INTERVAL_MS) {
            return;
        }
        LAST_REQUEST.put(player.getUUID(), new Object[]{key, now});
        Score score = findServable(player, id, version);
        if (score == null) {
            LOGGER.debug("Refused score request {} from {}", key, player.getGameProfile().getName());
            return;
        }
        byte[] bytes = BYTES.get(key);
        if (bytes == null) {
            bytes = ScorePayload.encode(score);
            // 手里旧版本的物品拿到的是存储里现在的内容，不按它要的版本号缓存（不能污染正在播放的那个版本）
            if (score.meta().version() == version) {
                BYTES.put(key, bytes);
            }
        }
        if (bytes.length > ChunkedTransfer.MAX_TOTAL) {
            LOGGER.warn("Score {} is too large to send ({} bytes)", key, bytes.length);
            return;
        }
        PlaybackNetwork.sendScore(player, id, version, bytes);
    }

    private static void onServerTick() {
        if (ACTIVE.isEmpty()) {
            return;
        }
        // 实体声源：实体已被移除或换了维度 → 丢掉（不调用回调）
        List<Playback> gone = null;
        for (Playback p : ACTIVE.values()) {
            if (p.entity != null && (p.entity.isRemoved() || p.entity.level() != p.level)) {
                if (gone == null) {
                    gone = new ArrayList<>();
                }
                gone.add(p);
            }
        }
        if (gone != null) {
            for (Playback p : gone) {
                ACTIVE.remove(p.source);
                sendStop(p);
                LOGGER.debug("Playback {} dropped: entity removed or changed dimension", p.source);
            }
        }
        List<Playback> done = null;
        for (Playback p : ACTIVE.values()) {
            p.ticks++;
            // 循环的播放没有“播完”：不移除、不调用回调（只有 stop / pause 能结束它）
            if (p.loopTicks <= 0 && p.ticks >= p.durationTicks) {
                if (done == null) {
                    done = new ArrayList<>();
                }
                done.add(p);
            }
        }
        if (done == null) {
            return;
        }
        for (Playback p : done) {
            if (ACTIVE.get(p.source) != p) {
                continue; // 前面某个回调已经停掉 / 顶替了它
            }
            ACTIVE.remove(p.source);
            sendStop(p);
            if (p.onComplete != null) {
                try {
                    p.onComplete.run();
                } catch (RuntimeException e) {
                    LOGGER.error("Playback completion callback at {} failed", p.source, e);
                }
            }
        }
    }

    private static void onChunkWatch(ServerPlayer player, ServerLevel level, ChunkPos pos) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Playback p : ACTIVE.values()) {
            if (p.level == level && pos.equals(p.source.chunk())) {
                PlaybackNetwork.send(player, p.startMessage());
            }
        }
    }

    /** 玩家开始跟踪一个实体（Forge 在实体的生成数据包之后触发）：它在播放就补发带当前进度的 PlayStart。 */
    private static void onStartTracking(ServerPlayer player, Entity target) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        Playback p = ACTIVE.get(entitySource(target));
        if (p != null && p.entity == target) {
            PlaybackNetwork.send(player, p.startMessage());
        }
    }

    private static void onLevelUnload(ServerLevel level) {
        ACTIVE.values().removeIf(p -> p.level == level);
    }

    private static void onServerStopped() {
        ACTIVE.clear();
        TRANSIENT.clear();
        BYTES.clear();
        LAST_REQUEST.clear();
        LegacySheetScores.clear();
    }

    private static void onLoggedOut(Player player) {
        LAST_REQUEST.remove(player.getUUID());
    }
}
