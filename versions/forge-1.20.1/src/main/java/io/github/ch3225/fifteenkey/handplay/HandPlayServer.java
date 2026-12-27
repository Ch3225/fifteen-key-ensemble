package io.github.ch3225.fifteenkey.handplay;

import net.minecraft.world.entity.player.Player;
import io.github.ch3225.fifteenkey.platform.Platform;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 手持演奏的服务端（只在服务端线程调用）：主手乐器 + 副手总谱，右键选声部后以玩家为声源自动演奏这个声部。
 *
 * <p>流程：{@link HandPlay} 拦下右键 → {@link #onUse}：
 * <ul>
 *   <li>这个玩家已经有会话（在演奏或已准备）→ 停止；</li>
 *   <li>总谱只有一个声部 → 直接 {@link #requestStart}；</li>
 *   <li>否则把声部表发给客户端（{@link HandPlayNetwork.PartList}），玩家点了一行后客户端回 {@link HandPlayNetwork.PartChoice}
 *       → {@link #onPartChosen} 核对（还是那份总谱、还是那件乐器）后 {@link #requestStart}。</li>
 * </ul>
 * {@link #requestStart} 是“玩家 P 选了总谱 S 的第 N 个声部、用乐器 I”变成开始的<b>唯一入口</b>：
 * 装了 {@link StartGate}（节拍器）且它接管时，会话进入 {@link State#READY}，等 {@link #startReady} 再真正开始；
 * 否则立刻开始（{@link State#PLAYING}）。</p>
 *
 * <p>演奏：只有选中的声部有乐器，乐器 = 手里乐器的编号（不管声部原本的乐器），其余声部 −1；声源 = 玩家
 * （{@link PlaybackServer#start(net.minecraft.world.entity.Entity, UUID, int[], Runnable)}）。超出乐器音域的音由客户端跳过。</p>
 *
 * <p>停止（每个服务端 tick 逐个会话检查，READY 和 PLAYING 都一样）：主手不再是那件乐器（换快捷栏、丢掉、换成别的）、
 * 副手不再是那份总谱、玩家死亡 / 被移除 / 换了维度、下线；再右键一次。自然播完清掉会话。动作栏告诉玩家开始、停止、播完。</p>
 */
public final class HandPlayServer {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String MSG_STARTED = "fifteen_key_ensemble.handplay.started";
    public static final String MSG_STOPPED = "fifteen_key_ensemble.handplay.stopped";
    public static final String MSG_FINISHED = "fifteen_key_ensemble.handplay.finished";
    public static final String MSG_UNREADABLE = "fifteen_key_ensemble.handplay.unreadable";

    /** 会话状态。 */
    public enum State {
        /** 已选好声部，等 {@link StartGate} 放行（节拍器的“已准备”）。 */
        READY,
        /** 正在演奏。 */
        PLAYING
    }

    /**
     * 一次开始请求：玩家 P 选了总谱 S（id + 版本）的第 part 个声部（从 0 起），用手里的乐器 I。
     *
     * @param partName        声部名（可为空）
     * @param instrumentItem  主手的乐器物品（停止条件按它比较）
     * @param instrumentId    它的 Music Maker 乐器编号
     */
    public record Request(ServerPlayer player, UUID scoreId, int scoreVersion, int part, String partName,
                          Item instrumentItem, int instrumentId) {
    }

    /**
     * 开始之前的关口（给节拍器用）。同时只有一个；没装时选好就立刻开始。
     */
    public interface StartGate {
        /**
         * 要不要接管这次开始。返回 true：会话进入 {@link State#READY}，停止条件照常检查，之后由接管者调用
         * {@link #startReady(ServerPlayer)} 真正开始（或会话被取消时收到 {@link #cancelled}）。返回 false：立刻开始。
         * 动作栏提示由接管者自己发。
         */
        boolean defer(Request request);

        /** READY 的会话被取消了（再右键、换手持物品、死亡、换维度、下线、服务器停止）。 */
        default void cancelled(Request request) {
        }
    }

    private static final class Session {
        final Request request;
        final ServerLevel level;
        State state = State.READY;

        Session(Request request) {
            this.request = request;
            this.level = request.player().serverLevel();
        }
    }

    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    /** 已发出选声部窗口、等玩家选的：玩家 → 发出的声部表。 */
    private static final Map<UUID, HandPlayNetwork.PartList> PENDING = new HashMap<>();
    /** 最近一次发给玩家的动作栏提示键（测试用）。 */
    private static final Map<UUID, String> LAST_NOTICE = new HashMap<>();
    private static @Nullable StartGate gate;

    private HandPlayServer() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void registerEvents() {
        // 右键入口已去掉（决策 #15：不再自动演奏，玩家在十五键界面里弹）；本类和开始关口先留着，等节拍器重新设计
        Platform.onServerTickEnd(HandPlayServer::onServerTick);
        Platform.onPlayerLoggedOut(HandPlayServer::onLoggedOut);
        Platform.onServerStopped(HandPlayServer::onServerStopped);
    }

    // ======================= 给节拍器的接口 =======================

    /** 装上 / 卸下开始关口（null = 卸下）。 */
    public static void setStartGate(@Nullable StartGate startGate) {
        gate = startGate;
    }

    /**
     * 选好的声部变成开始的唯一入口。关口接管时进入 READY；否则立刻开始。这个玩家原有的会话先停掉。
     */
    public static void requestStart(Request request) {
        ServerPlayer player = request.player();
        Session old = SESSIONS.get(player.getUUID());
        if (old != null) {
            end(player.getUUID(), old, null);
        }
        Session s = new Session(request);
        SESSIONS.put(player.getUUID(), s);
        StartGate g = gate;
        if (g != null && g.defer(request)) {
            return; // READY：等 startReady
        }
        startSession(s, 0);
    }

    /** 当前装着的关口（没有时 null）。 */
    public static @Nullable StartGate startGate() {
        return gate;
    }

    /** READY 的会话现在开始（节拍器放行）。没有 READY 的会话或开始失败时 false。 */
    public static boolean startReady(ServerPlayer player) {
        return startReady(player, 0);
    }

    /**
     * READY 的会话以指定进度开始（见 {@link PlaybackServer#start(net.minecraft.world.entity.Entity, UUID, int[], Runnable, long)}）：
     * 负数 = 再过这么多 tick 才起奏（节拍器的预备拍），正数 = 从这个位置接着进来（中途加入）。
     * 可以在 {@link StartGate#defer} 里调用（会话此时已是 READY）。
     */
    public static boolean startReady(ServerPlayer player, long startTicks) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null || s.state != State.READY) {
            return false;
        }
        return startSession(s, startTicks);
    }

    /** 这个玩家的会话状态；没有会话时 null。 */
    public static @Nullable State state(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        return s == null ? null : s.state;
    }

    /** 这个玩家的会话对应的请求；没有会话时 null。 */
    public static @Nullable Request request(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        return s == null ? null : s.request;
    }

    /** 停止这个玩家的手持演奏（READY 的取消、PLAYING 的停止），动作栏提示“已停止”。没有会话时 false。 */
    public static boolean stop(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null) {
            return false;
        }
        end(player.getUUID(), s, MSG_STOPPED);
        return true;
    }

    // ======================= 诊断（测试用） =======================

    /** 已发出、还在等玩家选的声部表；没有时 null。 */
    public static @Nullable HandPlayNetwork.PartList pendingChoice(ServerPlayer player) {
        return PENDING.get(player.getUUID());
    }

    /** 最近一次发给这个玩家的动作栏提示键；没有时 null。 */
    public static @Nullable String lastNotice(ServerPlayer player) {
        return LAST_NOTICE.get(player.getUUID());
    }

    /** 会话数。 */
    public static int sessionCount() {
        return SESSIONS.size();
    }

    // ======================= 交互 =======================

    /** 原来拦下的那一下右键（现在只有 GameTest 调用；调用方保证主手是乐器、副手是总谱）。 */
    static void onUse(ServerPlayer player) {
        UUID uid = player.getUUID();
        PENDING.remove(uid);
        Session s = SESSIONS.get(uid);
        if (s != null) {
            end(uid, s, MSG_STOPPED);
            return;
        }
        UUID scoreId = HandPlay.offhandScoreId(player);
        int ins = HandPlay.heldInstrument(player);
        if (scoreId == null || ins < 0) {
            return;
        }
        Score score = ScoreStorage.get(player.server).load(scoreId);
        if (score == null || score.parts().isEmpty()) {
            notice(player, Component.translatable(MSG_UNREADABLE), MSG_UNREADABLE);
            return;
        }
        int version = score.meta().version();
        if (score.parts().size() == 1) {
            requestStart(new Request(player, scoreId, version, 0, score.parts().get(0).name(),
                    player.getMainHandItem().getItem(), ins));
            return;
        }
        List<HandPlayNetwork.PartRow> rows = new ArrayList<>(score.parts().size());
        for (Part p : score.parts()) {
            rows.add(new HandPlayNetwork.PartRow(p.name(), p.defaultInstrument()));
            if (rows.size() >= HandPlayNetwork.MAX_PARTS) {
                break;
            }
        }
        HandPlayNetwork.PartList msg = new HandPlayNetwork.PartList(scoreId, version, ins, score.meta().title(), List.copyOf(rows));
        PENDING.put(uid, msg);
        HandPlayNetwork.sendPartList(player, msg);
    }

    /**
     * 客户端选了声部（网络消息，也给测试直接调用）。必须对得上最近一次发出的声部表，而且玩家此刻仍然拿着
     * 那件乐器和那份总谱；否则忽略。
     */
    public static void onPartChosen(ServerPlayer player, UUID scoreId, int version, int part) {
        UUID uid = player.getUUID();
        HandPlayNetwork.PartList pending = PENDING.get(uid);
        if (pending == null || !pending.scoreId().equals(scoreId) || pending.version() != version) {
            return;
        }
        if (part < 0 || part >= pending.parts().size()) {
            return;
        }
        PENDING.remove(uid);
        if (SESSIONS.containsKey(uid)) {
            return;
        }
        if (!scoreId.equals(HandPlay.offhandScoreId(player)) || HandPlay.heldInstrument(player) != pending.heldInstrument()) {
            LOGGER.debug("Part choice from {} ignored: held items changed", player.getGameProfile().getName());
            return;
        }
        requestStart(new Request(player, scoreId, version, part, pending.parts().get(part).name(),
                player.getMainHandItem().getItem(), pending.heldInstrument()));
    }

    // ======================= 内部 =======================

    private static boolean startSession(Session s, long startTicks) {
        Request r = s.request;
        ServerPlayer player = r.player();
        int[] ins = new int[r.part() + 1];
        java.util.Arrays.fill(ins, -1);
        ins[r.part()] = r.instrumentId();
        boolean ok = PlaybackServer.start(player, r.scoreId(), ins, () -> onFinished(s), startTicks);
        if (!ok) {
            if (SESSIONS.get(player.getUUID()) == s) {
                SESSIONS.remove(player.getUUID());
            }
            notice(player, Component.translatable(MSG_UNREADABLE), MSG_UNREADABLE);
            return false;
        }
        s.state = State.PLAYING;
        Component name = r.partName().isEmpty() ? Component.translatable("fifteen_key_ensemble.score.untitled") : Component.literal(r.partName());
        notice(player, Component.translatable(MSG_STARTED, r.part() + 1, name, r.instrumentItem().getDescription()), MSG_STARTED);
        return true;
    }

    /** 引擎的完成回调（服务端 tick 里）。 */
    private static void onFinished(Session s) {
        ServerPlayer player = s.request.player();
        if (SESSIONS.get(player.getUUID()) != s) {
            return;
        }
        SESSIONS.remove(player.getUUID());
        notice(player, Component.translatable(MSG_FINISHED), MSG_FINISHED);
    }

    /** 结束一个会话：PLAYING 的停掉播放，READY 的通知关口取消；messageKey 非 null 时发动作栏提示。 */
    private static void end(UUID uid, Session s, @Nullable String messageKey) {
        if (SESSIONS.get(uid) == s) {
            SESSIONS.remove(uid);
        }
        ServerPlayer player = s.request.player();
        if (s.state == State.PLAYING) {
            PlaybackServer.stop(player);
        } else {
            StartGate g = gate;
            if (g != null) {
                try {
                    g.cancelled(s.request);
                } catch (RuntimeException e) {
                    LOGGER.error("Start gate cancel callback failed", e);
                }
            }
        }
        if (messageKey != null) {
            notice(player, Component.translatable(messageKey), messageKey);
        }
    }

    private static void notice(ServerPlayer player, Component text, String key) {
        LAST_NOTICE.put(player.getUUID(), key);
        player.displayClientMessage(text, true);
    }

    /** 每个会话的停止条件；不用停时 null，停但不提示时 ""。 */
    private static @Nullable String stopReason(Session s) {
        ServerPlayer p = s.request.player();
        if (p.isRemoved() || p.hasDisconnected()) {
            return "";
        }
        if (!p.isAlive() || p.level() != s.level) {
            return MSG_STOPPED;
        }
        if (p.getMainHandItem().getItem() != s.request.instrumentItem()) {
            return MSG_STOPPED;
        }
        if (!s.request.scoreId().equals(HandPlay.offhandScoreId(p))) {
            return MSG_STOPPED;
        }
        if (s.state == State.PLAYING && !PlaybackServer.isPlaying(p)) {
            return ""; // 引擎那边已经没了（维度卸载等），只清掉会话
        }
        return null;
    }

    private static void onServerTick() {
        if (SESSIONS.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Session> e : new ArrayList<>(SESSIONS.entrySet())) {
            Session s = e.getValue();
            if (SESSIONS.get(e.getKey()) != s) {
                continue;
            }
            String reason = stopReason(s);
            if (reason != null) {
                end(e.getKey(), s, reason.isEmpty() ? null : reason);
            }
        }
    }

    private static void onLoggedOut(Player player) {
        UUID uid = player.getUUID();
        PENDING.remove(uid);
        LAST_NOTICE.remove(uid);
        Session s = SESSIONS.get(uid);
        if (s != null) {
            end(uid, s, null);
        }
    }

    private static void onServerStopped() {
        StartGate g = gate;
        if (g != null) {
            for (Session s : SESSIONS.values()) {
                if (s.state == State.READY) {
                    try {
                        g.cancelled(s.request);
                    } catch (RuntimeException e) {
                        LOGGER.error("Start gate cancel callback failed", e);
                    }
                }
            }
        }
        SESSIONS.clear();
        PENDING.clear();
        LAST_NOTICE.clear();
    }
}
