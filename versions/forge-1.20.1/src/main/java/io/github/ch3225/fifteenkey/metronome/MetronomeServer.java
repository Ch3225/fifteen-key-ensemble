package io.github.ch3225.fifteenkey.metronome;

import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import io.github.ch3225.fifteenkey.platform.Platform;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.play.ClickTrack;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxSync;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 合奏节拍器的服务端（只在服务端线程调用）：手持演奏的开始关口、“已准备”的玩家、正在进行的合奏。
 *
 * <p><b>时间线</b>：节拍器开始时在自己的位置播放“拍子轨”（{@link ClickTrack}，进度从 0 起），每个参加者以
 * {@code −预备拍} 的进度开始（{@link PlaybackServer} 的“将来开始”），所以都在预备拍结束的同一个服务端 tick 起奏；
 * 参加者的进度永远 = 拍子轨进度 − 预备拍。中途加入的玩家就以这个值开始（预备拍中为负 = 与大家一起起奏，之后为正 =
 * 从当前位置接着进来）。拍子轨的长度覆盖最长的参加者，所以“节拍器在运行” = 拍子轨在播放（方块状态 running 就是它的镜像）。</p>
 *
 * <p><b>谁是参加者</b>：开始时记下每个参加者那次播放的编号（{@link PlaybackServer#serial}）；之后编号不同 / 没在播放
 * = 这个参加者已经结束或被单独停掉（玩家再右键、换物品，音乐盒被取走东西等），只把它从名单里去掉，其余照常。
 * 名单空了 → 拍子轨停止、节拍器复位。合奏记在这里的静态表里，不在方块实体里，所以区块卸载期间照常进行。</p>
 *
 * <p>范围：节拍器中心 {@value #RANGE} 格内（直线距离）、同一维度。</p>
 */
public final class MetronomeServer {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final double RANGE = 16;

    public static final String MSG_READY = "fifteen_key_ensemble.metronome.ready";
    public static final String MSG_READY_LOST = "fifteen_key_ensemble.metronome.ready_lost";
    public static final String MSG_CLEARED = "fifteen_key_ensemble.metronome.cleared";
    public static final String MSG_NOBODY = "fifteen_key_ensemble.metronome.nobody";
    public static final String MSG_STARTED = "fifteen_key_ensemble.metronome.started";
    public static final String MSG_STOPPED = "fifteen_key_ensemble.metronome.stopped";
    public static final String MSG_CLICKS_ON = "fifteen_key_ensemble.metronome.clicks_on";
    public static final String MSG_CLICKS_OFF = "fifteen_key_ensemble.metronome.clicks_off";

    /** 一个已准备的玩家：选的是哪台节拍器（当时最近的一台）。 */
    private record Ready(HandPlayServer.Request request, ServerLevel level, BlockPos metronome) {
    }

    /** 一个参加者：玩家（实体声源）或合奏音乐盒（方块声源），以及开始时那次播放的编号。 */
    private record Participant(@Nullable ServerPlayer player, @Nullable BlockPos box, long serial) {
        boolean alive(ServerLevel level) {
            return player != null ? PlaybackServer.serial(player) == serial : PlaybackServer.serial(level, box) == serial;
        }
    }

    /** 一次合奏。 */
    private static final class Ensemble {
        final ServerLevel level;
        final BlockPos pos;
        /** 领奏总谱（预备拍和演奏中拍子的速度、拍号取自它）。 */
        final Score lead;
        final int leadIn;
        final List<Participant> participants = new ArrayList<>();
        /** 时间线上最后一个参加者结束的进度（= 参加者里最大的播放长度）。 */
        long endTicks;
        boolean clicks;
        long clickSerial = -1;

        Ensemble(ServerLevel level, BlockPos pos, Score lead, int leadIn, boolean clicks) {
            this.level = level;
            this.pos = pos;
            this.lead = lead;
            this.leadIn = leadIn;
            this.clicks = clicks;
        }
    }

    /** 维度 + 位置。 */
    private record Key(ServerLevel level, BlockPos pos) {
    }

    private static final Map<UUID, Ready> READY = new LinkedHashMap<>();
    private static final Map<Key, Ensemble> ENSEMBLES = new LinkedHashMap<>();
    /** 最近一次发给玩家的动作栏提示键（测试用）。 */
    private static final Map<UUID, String> LAST_NOTICE = new HashMap<>();

    /** 手持演奏的开始关口：16 格内有节拍器时接管。 */
    private static final HandPlayServer.StartGate GATE = new HandPlayServer.StartGate() {
        @Override
        public boolean defer(HandPlayServer.Request request) {
            return onStartRequest(request);
        }

        @Override
        public void cancelled(HandPlayServer.Request request) {
            Ready r = READY.get(request.player().getUUID());
            if (r != null && r.request() == request) {
                READY.remove(request.player().getUUID());
            }
        }
    };

    private MetronomeServer() {
    }

    /** 在 mod 构造器里调用（两端）：事件 + 装上手持演奏的开始关口。 */
    static void registerEvents() {
        Platform.onServerTickEnd(MetronomeServer::onServerTick);
        Platform.onServerStopped(MetronomeServer::onServerStopped);
        Platform.onRightClickBlock(MetronomeServer::onRightClickBlock);
        HandPlayServer.setStartGate(GATE);
    }

    /** 节拍器的开始关口（测试里换掉关口后用它装回去）。 */
    public static HandPlayServer.StartGate gate() {
        return GATE;
    }

    // ======================= 查询 =======================

    /** 这台节拍器是否在运行（有合奏、拍子轨还在播）。 */
    public static boolean isRunning(ServerLevel level, BlockPos pos) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        return e != null && PlaybackServer.serial(level, pos) == e.clickSerial;
    }

    /** 这个玩家已准备时选的节拍器位置；没有准备时 null。 */
    public static @Nullable BlockPos readyAt(ServerPlayer player) {
        Ready r = READY.get(player.getUUID());
        return r == null ? null : r.metronome();
    }

    /** 这台节拍器的合奏里还在演奏的参加者数；没在运行时 0。 */
    public static int participantCount(ServerLevel level, BlockPos pos) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        return e == null ? 0 : e.participants.size();
    }

    /** 这台节拍器的合奏的预备拍 tick 数；没在运行时 −1。 */
    public static int leadInTicks(ServerLevel level, BlockPos pos) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        return e == null ? -1 : e.leadIn;
    }

    /** 这台节拍器的合奏时间线的当前进度（预备拍中为负）；没在运行时 Long.MIN_VALUE。 */
    public static long timelineTicks(ServerLevel level, BlockPos pos) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        return e == null || !isRunning(level, pos) ? Long.MIN_VALUE
                : ClickTrack.joinStartTicks(PlaybackServer.elapsedTicks(level, pos), e.leadIn);
    }

    /** 最近一次发给这个玩家的（节拍器的）动作栏提示键；没有时 null。 */
    public static @Nullable String lastNotice(ServerPlayer player) {
        return LAST_NOTICE.get(player.getUUID());
    }

    /** 已准备的玩家数（测试用）。 */
    public static int readyCount() {
        return READY.size();
    }

    // ======================= 关口 =======================

    /** 玩家选好了声部：16 格内最近的节拍器没在运行 → 已准备；在运行 → 从当前位置加入；附近没有 → 不管（立刻独奏）。 */
    private static boolean onStartRequest(HandPlayServer.Request request) {
        ServerPlayer player = request.player();
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        BlockPos nearest = nearestMetronome(level, player.position());
        if (nearest == null) {
            return false;
        }
        Ensemble e = ENSEMBLES.get(new Key(level, nearest));
        if (e != null && isRunning(level, nearest)) {
            join(e, player);
            return true;
        }
        READY.put(player.getUUID(), new Ready(request, level, nearest));
        notice(player, Component.translatable(MSG_READY), MSG_READY);
        return true;
    }

    /** 中途加入：参加者的进度 = 拍子轨进度 − 预备拍（预备拍中为负，与大家同时起奏）。 */
    private static void join(Ensemble e, ServerPlayer player) {
        long start = ClickTrack.joinStartTicks(PlaybackServer.elapsedTicks(e.level, e.pos), e.leadIn);
        if (!HandPlayServer.startReady(player, start)) {
            return; // 读不出来：手持演奏自己已提示
        }
        e.participants.add(new Participant(player, null, PlaybackServer.serial(player)));
        long end = PlaybackServer.durationTicks(player);
        if (end > e.endTicks) {
            e.endTicks = end;
            restartClicks(e); // 拍子轨要覆盖到这个人结束
        }
        LOGGER.debug("Player {} joined the ensemble at {} at {} ticks", player.getGameProfile().getName(), e.pos, start);
    }

    // ======================= 开始 / 停止 =======================

    /** 右键 / 红石上升沿：在运行就停止，否则开始。clicker = 右键的玩家（红石时 null，不提示）。 */
    public static void toggle(ServerLevel level, BlockPos pos, @Nullable ServerPlayer clicker) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        if (e != null && isRunning(level, pos)) {
            stop(e, clicker);
        } else {
            start(level, pos.immutable(), clicker);
        }
    }

    /**
     * 开始：选了这台节拍器、仍在范围内的已准备玩家 + 范围内有内容、没在播放的合奏音乐盒，全部以 −预备拍 开始；
     * 节拍器自己从 0 播拍子轨。领奏总谱 = 第一个准备的人的总谱，没有人时 = 最近的音乐盒的。
     */
    private static void start(ServerLevel level, BlockPos pos, @Nullable ServerPlayer clicker) {
        ENSEMBLES.remove(new Key(level, pos)); // 拍子轨已没了的旧记录
        List<Ready> readies = new ArrayList<>();
        for (Ready r : READY.values()) {
            ServerPlayer p = r.request().player();
            if (r.level() == level && r.metronome().equals(pos) && HandPlayServer.state(p) == HandPlayServer.State.READY
                    && HandPlayServer.request(p) == r.request() && inRange(p, level, pos)) {
                readies.add(r);
            }
        }
        List<MusicBoxBlockEntity> boxes = new ArrayList<>();
        for (BlockEntity be : MusicBoxSync.blockEntitiesNear(level, Vec3.atCenterOf(pos), RANGE)) {
            if (be instanceof MusicBoxBlockEntity box && box.readyForEnsemble()) {
                boxes.add(box);
            }
        }
        Vec3 c = Vec3.atCenterOf(pos);
        boxes.sort(Comparator.comparingDouble(b -> Vec3.atCenterOf(b.getBlockPos()).distanceToSqr(c)));
        if (readies.isEmpty() && boxes.isEmpty()) {
            notice(clicker, Component.translatable(MSG_NOBODY), MSG_NOBODY);
            return;
        }
        Score lead = null;
        for (Ready r : readies) {
            lead = ScoreStorage.get(level.getServer()).load(r.request().scoreId());
            if (lead != null) {
                break;
            }
        }
        for (int i = 0; lead == null && i < boxes.size(); i++) {
            lead = boxes.get(i).scoreForEnsemble();
        }
        if (lead == null) { // 都读不出来：各参加者的开始也会失败并各自提示；预备拍按 4/4、120 bpm
            lead = new Score(new ScoreMeta("", "", 1), TempoMap.constant(TempoMap.DEFAULT_BPM100), TimeSigMap.COMMON,
                    KeySigMap.C_MAJOR, List.of());
        }
        int leadIn = ClickTrack.leadInTicks(lead);
        boolean clicks = level.getBlockEntity(pos) instanceof MetronomeBlockEntity mbe && mbe.clicksDuringPiece();
        Ensemble e = new Ensemble(level, pos, lead, leadIn, clicks);
        for (Ready r : readies) {
            ServerPlayer p = r.request().player();
            READY.remove(p.getUUID());
            if (HandPlayServer.startReady(p, -leadIn)) {
                e.participants.add(new Participant(p, null, PlaybackServer.serial(p)));
                e.endTicks = Math.max(e.endTicks, PlaybackServer.durationTicks(p));
            }
        }
        for (MusicBoxBlockEntity box : boxes) {
            BlockPos bp = box.getBlockPos().immutable();
            if (box.start(-leadIn) == MusicBoxBlockEntity.StartResult.STARTED) {
                e.participants.add(new Participant(null, bp, PlaybackServer.serial(level, bp)));
                e.endTicks = Math.max(e.endTicks, PlaybackServer.durationTicks(level, bp));
            }
        }
        if (e.participants.isEmpty()) {
            notice(clicker, Component.translatable(MSG_NOBODY), MSG_NOBODY);
            return;
        }
        restartClicks(e);
        ENSEMBLES.put(new Key(level, pos), e);
        List<ServerPlayer> playing = new ArrayList<>();
        for (Participant p : e.participants) {
            if (p.player() != null) {
                playing.add(p.player());
            }
        }
        io.github.ch3225.fifteenkey.advance.Achievements.onEnsembleStarted(clicker, playing, e.participants.size());
        syncBlock(level, pos);
        notice(clicker, Component.translatable(MSG_STARTED, e.participants.size(), ClickTrack.countInBeats(lead)), MSG_STARTED);
        LOGGER.debug("Ensemble started at {}: {} participants, lead-in {} ticks", pos, e.participants.size(), leadIn);
    }

    /** （重新）播放拍子轨：从拍子轨当前的进度起（第一次从 0 起），覆盖到 endTicks。 */
    private static void restartClicks(Ensemble e) {
        long at = e.clickSerial >= 0 && PlaybackServer.serial(e.level, e.pos) == e.clickSerial
                ? PlaybackServer.elapsedTicks(e.level, e.pos) : 0;
        Score track = ClickTrack.build(e.lead, e.leadIn, e.endTicks / (double) ClickTrack.TICKS_PER_SECOND, e.clicks);
        UUID id = PlaybackServer.registerTransient(track);
        PlaybackServer.start(e.level, e.pos, id, new int[]{ClickTrack.CLICK_INSTRUMENT}, null, at);
        e.clickSerial = PlaybackServer.serial(e.level, e.pos);
    }

    /** 停止：它启动的、还在演奏的全部停止；选了它的已准备玩家也取消准备。 */
    private static void stop(Ensemble e, @Nullable ServerPlayer clicker) {
        ENSEMBLES.remove(new Key(e.level, e.pos));
        for (Participant p : e.participants) {
            if (!p.alive(e.level)) {
                continue;
            }
            if (p.player() != null) {
                HandPlayServer.stop(p.player());
            } else if (e.level.isLoaded(p.box()) && e.level.getBlockEntity(p.box()) instanceof MusicBoxBlockEntity box) {
                box.stop();
            } else {
                PlaybackServer.stop(e.level, p.box());
            }
        }
        if (PlaybackServer.serial(e.level, e.pos) == e.clickSerial) {
            PlaybackServer.stop(e.level, e.pos);
        }
        clearReady(e.level, e.pos);
        syncBlock(e.level, e.pos);
        notice(clicker, Component.translatable(MSG_STOPPED), MSG_STOPPED);
    }

    /** 选了这台节拍器的已准备玩家全部取消准备（提示“合奏已停止，取消准备”）。 */
    private static void clearReady(ServerLevel level, BlockPos pos) {
        for (Ready r : new ArrayList<>(READY.values())) {
            if (r.level() == level && r.metronome().equals(pos)) {
                ServerPlayer p = r.request().player();
                READY.remove(p.getUUID());
                HandPlayServer.stop(p);
                notice(p, Component.translatable(MSG_CLEARED), MSG_CLEARED);
            }
        }
    }

    /** 潜行右键：切换“演奏中也打拍子”；在运行时拍子轨立刻按新设置从当前位置接着播。 */
    public static void toggleClicks(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        if (!(level.getBlockEntity(pos) instanceof MetronomeBlockEntity be)) {
            return;
        }
        boolean on = !be.clicksDuringPiece();
        be.setClicksDuringPiece(on);
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        if (e != null && isRunning(level, pos)) {
            e.clicks = on;
            restartClicks(e);
        }
        notice(player, Component.translatable(on ? MSG_CLICKS_ON : MSG_CLICKS_OFF), on ? MSG_CLICKS_ON : MSG_CLICKS_OFF);
    }

    /** 方块被换掉（破坏、爆炸）：合奏停止，选了它的已准备玩家取消准备。 */
    static void onRemoved(ServerLevel level, BlockPos pos) {
        Ensemble e = ENSEMBLES.get(new Key(level, pos));
        if (e != null) {
            stop(e, null);
        } else {
            clearReady(level, pos);
        }
    }

    // ======================= 内部 =======================

    private static boolean inRange(Entity entity, ServerLevel level, BlockPos pos) {
        return entity.level() == level && !entity.isRemoved()
                && entity.position().distanceToSqr(Vec3.atCenterOf(pos)) <= RANGE * RANGE;
    }

    /** 离这个位置最近的（范围内的）节拍器；没有时 null。 */
    private static @Nullable BlockPos nearestMetronome(ServerLevel level, Vec3 at) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockEntity be : MusicBoxSync.blockEntitiesNear(level, at, RANGE)) {
            if (be instanceof MetronomeBlockEntity) {
                double d = Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(at);
                if (d < bestD) {
                    bestD = d;
                    best = be.getBlockPos().immutable();
                }
            }
        }
        return best;
    }

    private static boolean metronomeAt(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(MetronomeRegistry.BLOCK.get());
    }

    private static void syncBlock(ServerLevel level, BlockPos pos) {
        if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof MetronomeBlockEntity be) {
            be.syncRunningState();
        }
    }

    private static void notice(@Nullable ServerPlayer player, Component text, String key) {
        if (player == null) {
            return;
        }
        LAST_NOTICE.put(player.getUUID(), key);
        player.displayClientMessage(text, true);
    }

    // ======================= 事件 =======================

    /**
     * 每个服务端 tick：已准备的玩家离开了范围 / 节拍器没了 → 取消准备；合奏的名单去掉已结束的参加者，
     * 名单空了或拍子轨没了 → 节拍器复位。
     */
    private static void onServerTick() {
        if (!READY.isEmpty()) {
            for (Ready r : new ArrayList<>(READY.values())) {
                ServerPlayer p = r.request().player();
                if (READY.get(p.getUUID()) != r) {
                    continue;
                }
                if (HandPlayServer.request(p) != r.request() || HandPlayServer.state(p) != HandPlayServer.State.READY) {
                    READY.remove(p.getUUID()); // 手持演奏那边已经结束了这个会话
                    continue;
                }
                if (!metronomeAt(r.level(), r.metronome()) || !inRange(p, r.level(), r.metronome())) {
                    READY.remove(p.getUUID());
                    HandPlayServer.stop(p);
                    notice(p, Component.translatable(MSG_READY_LOST), MSG_READY_LOST);
                }
            }
        }
        if (ENSEMBLES.isEmpty()) {
            return;
        }
        for (Ensemble e : new ArrayList<>(ENSEMBLES.values())) {
            Key key = new Key(e.level, e.pos);
            if (ENSEMBLES.get(key) != e) {
                continue;
            }
            e.participants.removeIf(p -> !p.alive(e.level));
            boolean clickGone = PlaybackServer.serial(e.level, e.pos) != e.clickSerial;
            if (e.participants.isEmpty() || clickGone) {
                ENSEMBLES.remove(key);
                if (!clickGone) {
                    PlaybackServer.stop(e.level, e.pos);
                }
                syncBlock(e.level, e.pos);
                LOGGER.debug("Ensemble at {} ended", e.pos);
            }
        }
    }

    /**
     * 潜行右键节拍器时由我们处理（切换演奏中打拍子），不交给手里物品的 useOn：原版规则下手里拿着东西时潜行右键
     * 不会调用方块的 use，拿着乐器 + 总谱准备好的人就没法切换。例外：主手是方块物品时照常（潜行贴着节拍器放方块）。
     * 两端都取消事件，服务端主手那一次执行切换。
     */
    private static @Nullable InteractionResult onRightClickBlock(Player player, Level level, InteractionHand hand,
                                                                BlockPos pos) {
        if (!player.isShiftKeyDown()
                || !level.getBlockState(pos).is(MetronomeRegistry.BLOCK.get())
                || player.getMainHandItem().getItem() instanceof BlockItem) {
            return null;
        }
        if (hand == InteractionHand.MAIN_HAND && level instanceof ServerLevel sl
                && player instanceof ServerPlayer sp) {
            toggleClicks(sl, pos, sp);
        }
        return InteractionResult.SUCCESS;
    }

    private static void onServerStopped() {
        READY.clear();
        ENSEMBLES.clear();
        LAST_NOTICE.clear();
    }
}
