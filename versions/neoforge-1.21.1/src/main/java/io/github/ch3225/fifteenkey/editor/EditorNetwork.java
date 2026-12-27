package io.github.ch3225.fifteenkey.editor;

import io.github.ch3225.fifteenkey.core.editor.LibraryView;
import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.client.EditorClient;
import io.github.ch3225.fifteenkey.handplay.HandPlayNetwork;
import io.github.ch3225.fifteenkey.play.PlaybackNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 编辑器的网络通道 {@code fifteen_key_ensemble:main}（两端都加载；客户端处理只在 lambda 里转给
 * {@link EditorClient}，专用服务器上不会加载客户端类）。
 *
 * <p>消息（乐谱一律是 {@link ScorePayload} 的压缩 NBT，按 {@link ChunkedTransfer} 切片，每片一个包，头信息每片都带）：</p>
 * <pre>
 * 0 OpenChunk   S→C  offhand: bool, id: 有无 + UUID, version: int, 分片（transferId, index, count, totalLength: varint; data: byte[] ≤ 30000）
 * 1 SaveChunk   C→S  offhand: bool, id: 有无 + UUID（没有 = 新建）, baseVersion: int, sign: byte（0 不署名 / 1 新出一首 / 2 更新）, 分片（同上）
 * 2 SaveResult  S→C  ok: bool, id: 有无 + UUID（成功时的总谱 id，新建时是新 id）, version: int, messageKey: string ≤ 256
 * 3–6           播放消息，见 {@link PlaybackNetwork}
 * 7–8           空号（原手持演奏消息，协议 "8" 起删掉）
 * 10–11         播放循环 / 混音更新（S→C），见 {@link PlaybackNetwork}
 * 12 LibraryState  S→C  手里这张的署名情况和玩家自己的曲库（{@link LibraryView}）：signed: bool, signer: string, update: 有无 + UUID,
 *                       updateTitle: string, slots: varint, 首数: varint, 每首 id: UUID, title: string, rev / parts: varint, readable: bool
 * 13 LibraryTake   C→S  offhand: bool, piece: UUID（把自己曲库里的一首取到手里这张空白总谱上）
 * 14 LibraryRemove C→S  offhand: bool, piece: UUID（从自己的曲库里拿掉一首）
 * 20            预置总谱列表（S→C），见 {@code PresetNetwork}
 * 30            合奏音乐盒各声部音量 / 开关（C→S），见 {@code MusicBoxNetwork}
 * </pre>
 */
public final class EditorNetwork {
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 协议版本：两端不同时拒绝连接。消息格式变了就改它。"2"：加了播放消息 3–6（{@link PlaybackNetwork}）；
     * "3"：加了手持演奏消息 7–8，PlayStart / PlayStop 开始使用实体声源（kind 1，格式不变）；
     * "8"：删掉消息 7–8（选声部窗口随手持自动演奏的入口一起去掉）；
     * "4"：节拍器——PlayStart 的 elapsedTicks 可以是负数（将来开始），乐器编号可以是节拍声 {@code ClickTrack.CLICK_INSTRUMENT}
     * （字节格式不变，但旧客户端会把负数当 0、把节拍声当无效乐器，所以升版本）。
     */
    public static final String PROTOCOL = "14"; // "13" → "14"：PlayStart 加了 tempo（音乐盒的播放速度），FollowReport 的 flags 加了“调慢了”；"12" → "13"：新消息 FollowReport（跟弹的结算，成就用）；"11" → "12"：SaveChunk 加署名标记，新消息 12 LibraryState、13 LibraryTake、14 LibraryRemove；"10" → "11"：新消息 33 Seek，音乐盒界面多两个数据槽；"9" → "10"：PresetList 每首加曲目来源（work、reference）；"8" → "9"：新消息 31 PickPreset、32 PickInstrument；"7" → "8"（lane FB）：删掉消息 7–8；"4" → "5"（lane PC）：PlayStart 加 loopTicks，新消息 10 PlayLoop；"5" → "6"（lane PU）：新消息 20 PresetList（预置总谱列表）；"6" → "7"（lane MB2）：PlayStart 末尾加各声部混音，新消息 11 PlayMix、30 SetMix
    public static final ResourceLocation CHANNEL_ID = ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "main");

    private static boolean registered;
    private static final AtomicInteger NEXT_TRANSFER = new AtomicInteger(1);
    /** 服务端：每个玩家一个保存接收状态（只在服务端线程访问）。 */
    private static final Map<UUID, ChunkedTransfer.Receiver<SaveHeader>> SAVE_RECEIVERS = new HashMap<>();

    private EditorNetwork() {
    }

    // ======================= 消息 =======================

    /** S→C：打开编辑器的一个分片。 */
    public record OpenChunk(boolean offhand, @Nullable UUID id, int version, ChunkedTransfer.Chunk chunk) implements CustomPacketPayload {
        public static final Type<OpenChunk> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "open_chunk"));
        public static final StreamCodec<FriendlyByteBuf, OpenChunk> CODEC =
                StreamCodec.ofMember(OpenChunk::encode, OpenChunk::decode);

        @Override
        public Type<OpenChunk> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(offhand);
            writeOptionalId(buf, id);
            buf.writeInt(version);
            writeChunk(buf, chunk);
        }

        static OpenChunk decode(FriendlyByteBuf buf) {
            return new OpenChunk(buf.readBoolean(), readOptionalId(buf), buf.readInt(), readChunk(buf));
        }

        public InteractionHand hand() {
            return offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        }
    }

    /** C→S：保存的一个分片。 */
    public record SaveChunk(boolean offhand, @Nullable UUID id, int baseVersion, int sign, ChunkedTransfer.Chunk chunk) implements CustomPacketPayload {
        public static final Type<SaveChunk> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "save_chunk"));
        public static final StreamCodec<FriendlyByteBuf, SaveChunk> CODEC =
                StreamCodec.ofMember(SaveChunk::encode, SaveChunk::decode);

        @Override
        public Type<SaveChunk> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(offhand);
            writeOptionalId(buf, id);
            buf.writeInt(baseVersion);
            buf.writeByte(sign);
            writeChunk(buf, chunk);
        }

        static SaveChunk decode(FriendlyByteBuf buf) {
            return new SaveChunk(buf.readBoolean(), readOptionalId(buf), buf.readInt(), buf.readByte(), readChunk(buf));
        }
    }

    /** S→C：保存结果。 */
    public record SaveResult(boolean ok, @Nullable UUID id, int version, String messageKey) implements CustomPacketPayload {
        public static final Type<SaveResult> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "save_result"));
        public static final StreamCodec<FriendlyByteBuf, SaveResult> CODEC =
                StreamCodec.ofMember(SaveResult::encode, SaveResult::decode);

        @Override
        public Type<SaveResult> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(ok);
            writeOptionalId(buf, id);
            buf.writeInt(version);
            buf.writeUtf(messageKey, 256);
        }

        static SaveResult decode(FriendlyByteBuf buf) {
            return new SaveResult(buf.readBoolean(), readOptionalId(buf), buf.readInt(), buf.readUtf(256));
        }
    }

    /** S→C：手里这张的署名情况和玩家自己的曲库。打开编辑器之前、每次保存 / 署名之后、拿掉之后发。 */
    public record LibraryState(LibraryView view) implements CustomPacketPayload {
        public static final Type<LibraryState> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "library_state"));
        public static final StreamCodec<FriendlyByteBuf, LibraryState> CODEC =
                StreamCodec.ofMember(LibraryState::encode, LibraryState::decode);

        @Override
        public Type<LibraryState> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(view.signed());
            writeText(buf, view.signer());
            writeOptionalId(buf, view.update());
            writeText(buf, view.updateTitle());
            buf.writeVarInt(view.slots());
            buf.writeVarInt(view.pieces().size());
            for (LibraryView.Entry e : view.pieces()) {
                buf.writeUUID(e.id());
                writeText(buf, e.title());
                buf.writeVarInt(e.rev());
                buf.writeVarInt(e.parts());
                buf.writeBoolean(e.readable());
            }
        }

        static LibraryState decode(FriendlyByteBuf buf) {
            boolean signed = buf.readBoolean();
            String signer = buf.readUtf(MAX_TEXT);
            UUID update = readOptionalId(buf);
            String updateTitle = buf.readUtf(MAX_TEXT);
            int slots = buf.readVarInt();
            int n = buf.readVarInt();
            List<LibraryView.Entry> pieces = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                pieces.add(new LibraryView.Entry(buf.readUUID(), buf.readUtf(MAX_TEXT), buf.readVarInt(), buf.readVarInt(),
                        buf.readBoolean()));
            }
            return new LibraryState(new LibraryView(true, signed, signer, update, updateTitle, slots, pieces));
        }
    }

    /** C→S：把自己曲库里的一首取到手里这张还没写东西的总谱上。 */
    public record LibraryTake(boolean offhand, UUID piece) implements CustomPacketPayload {
        public static final Type<LibraryTake> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "library_take"));
        public static final StreamCodec<FriendlyByteBuf, LibraryTake> CODEC =
                StreamCodec.ofMember(LibraryTake::encode, LibraryTake::decode);

        @Override
        public Type<LibraryTake> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(offhand);
            buf.writeUUID(piece);
        }

        static LibraryTake decode(FriendlyByteBuf buf) {
            return new LibraryTake(buf.readBoolean(), buf.readUUID());
        }
    }

    /** C→S：从自己的曲库里拿掉一首（手只用来重算手里这张的署名情况）。 */
    public record LibraryRemove(boolean offhand, UUID piece) implements CustomPacketPayload {
        public static final Type<LibraryRemove> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "library_remove"));
        public static final StreamCodec<FriendlyByteBuf, LibraryRemove> CODEC =
                StreamCodec.ofMember(LibraryRemove::encode, LibraryRemove::decode);

        @Override
        public Type<LibraryRemove> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(offhand);
            buf.writeUUID(piece);
        }

        static LibraryRemove decode(FriendlyByteBuf buf) {
            return new LibraryRemove(buf.readBoolean(), buf.readUUID());
        }
    }

    /** 保存传输的头信息（取自第 0 片）。 */
    private record SaveHeader(InteractionHand hand, @Nullable UUID id, int baseVersion, int sign) {
    }

    /** 曲库消息里标题、名字最长几个字符。 */
    private static final int MAX_TEXT = 256;

    /** 写一段文字；太长（曲库文件或物品被人在外面改过）就截断，不让发包出错断线。 */
    private static void writeText(FriendlyByteBuf buf, String s) {
        buf.writeUtf(s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s, MAX_TEXT);
    }

    private static InteractionHand hand(boolean offhand) {
        return offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private static void writeOptionalId(FriendlyByteBuf buf, @Nullable UUID id) {
        buf.writeBoolean(id != null);
        if (id != null) {
            buf.writeUUID(id);
        }
    }

    private static @Nullable UUID readOptionalId(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readUUID() : null;
    }

    private static void writeChunk(FriendlyByteBuf buf, ChunkedTransfer.Chunk c) {
        buf.writeVarInt(c.transferId());
        buf.writeVarInt(c.index());
        buf.writeVarInt(c.count());
        buf.writeVarInt(c.totalLength());
        buf.writeByteArray(c.data());
    }

    private static ChunkedTransfer.Chunk readChunk(FriendlyByteBuf buf) {
        return new ChunkedTransfer.Chunk(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readByteArray(ChunkedTransfer.MAX_CHUNK));
    }

    // ======================= 注册 =======================

    /** 在 mod 构造器里调用（两端）：登记全部消息，平台层在注册事件里交给加载器。 */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        Platform.protocolVersion(PROTOCOL);
        Platform.playToClient(OpenChunk.TYPE, OpenChunk.CODEC, msg -> EditorClient.onOpenChunk(msg));
        Platform.playToServer(SaveChunk.TYPE, SaveChunk.CODEC, (msg, player) -> receiveSave(player, msg));
        Platform.playToClient(SaveResult.TYPE, SaveResult.CODEC, msg -> EditorClient.onSaveResult(msg));
        Platform.playToClient(LibraryState.TYPE, LibraryState.CODEC, msg -> EditorClient.onLibraryState(msg));
        Platform.playToServer(LibraryTake.TYPE, LibraryTake.CODEC, (msg, player) -> receiveTake(player, msg));
        Platform.playToServer(LibraryRemove.TYPE, LibraryRemove.CODEC, (msg, player) -> receiveRemove(player, msg));
        // 播放消息
        PlaybackNetwork.register();
        // 预置总谱列表同步
        io.github.ch3225.fifteenkey.score.PresetNetwork.register();
        // 合奏音乐盒界面消息
        io.github.ch3225.fifteenkey.musicbox.MusicBoxNetwork.register();
        // 跟弹的结算（成就）
        io.github.ch3225.fifteenkey.advance.FollowReport.register();
    }

    /** 消息是否已登记（测试用）。 */
    public static boolean isRegistered() {
        return registered;
    }

    // ======================= 发送 =======================

    /** 服务端 → 客户端：打开编辑器。乐谱太大（压缩后超过 2 MB）时不发，返回 false。 */
    public static boolean sendOpen(ServerPlayer player, InteractionHand hand, @Nullable UUID id, int version, Score score) {
        byte[] bytes = ScorePayload.encode(score);
        if (bytes.length > ChunkedTransfer.MAX_TOTAL) {
            return false;
        }
        boolean offhand = hand == InteractionHand.OFF_HAND;
        for (ChunkedTransfer.Chunk c : ChunkedTransfer.split(NEXT_TRANSFER.getAndIncrement(), bytes)) {
            Platform.sendToPlayer(player, new OpenChunk(offhand, id, version, c));
        }
        return true;
    }

    /** 服务端 → 客户端：玩家自己的曲库和这只手里这张总谱的署名情况。 */
    public static void sendLibrary(ServerPlayer player, InteractionHand hand) {
        Platform.sendToPlayer(player, new LibraryState(LibraryHandler.view(player, player.getItemInHand(hand))));
    }

    /** 客户端 → 服务端：取出曲库里的一首。 */
    public static void sendTake(InteractionHand hand, UUID piece) {
        Platform.sendToServer(new LibraryTake(hand == InteractionHand.OFF_HAND, piece));
    }

    /** 客户端 → 服务端：从曲库里拿掉一首。 */
    public static void sendRemove(InteractionHand hand, UUID piece) {
        Platform.sendToServer(new LibraryRemove(hand == InteractionHand.OFF_HAND, piece));
    }

    /**
     * 客户端 → 服务端：保存。乐谱太大时不发，返回 false。
     *
     * @param sign 署名标记（{@link ScoreSaveHandler#SIGN_NONE} 等）
     */
    public static boolean sendSave(InteractionHand hand, @Nullable UUID id, int baseVersion, Score score, int sign) {
        byte[] bytes = ScorePayload.encode(score);
        if (bytes.length > ChunkedTransfer.MAX_TOTAL) {
            return false;
        }
        boolean offhand = hand == InteractionHand.OFF_HAND;
        for (ChunkedTransfer.Chunk c : ChunkedTransfer.split(NEXT_TRANSFER.getAndIncrement(), bytes)) {
            Platform.sendToServer(new SaveChunk(offhand, id, baseVersion, sign, c));
        }
        return true;
    }

    private static void sendResult(ServerPlayer player, ScoreSaveHandler.Result r) {
        Platform.sendToPlayer(player, new SaveResult(r.ok(), r.id(), r.version(), r.messageKey()));
    }

    // ======================= 接收 =======================

    /** 服务端线程：拼保存分片，拼完后解码、保存、回复结果。 */
    private static void receiveSave(ServerPlayer player, SaveChunk msg) {
        long now = System.currentTimeMillis();
        SAVE_RECEIVERS.values().removeIf(r -> r.dropIfStale(now) || !r.inProgress());
        ChunkedTransfer.Receiver<SaveHeader> receiver =
                SAVE_RECEIVERS.computeIfAbsent(player.getUUID(), k -> new ChunkedTransfer.Receiver<>());
        ChunkedTransfer.Completed<SaveHeader> done =
                receiver.accept(new SaveHeader(hand(msg.offhand()), msg.id(), msg.baseVersion(), msg.sign()), msg.chunk(), now);
        if (!receiver.inProgress()) {
            SAVE_RECEIVERS.remove(player.getUUID());
        }
        if (done == null) {
            return;
        }
        Score score;
        try {
            score = ScorePayload.decode(done.data());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Bad score data from {}: {}", player.getGameProfile().getName(), e.getMessage());
            sendResult(player, ScoreSaveHandler.Result.fail(ScoreSaveHandler.MSG_BAD_DATA));
            return;
        }
        SaveHeader h = done.meta();
        ScoreSaveHandler.Result result = ScoreSaveHandler.apply(player, h.hand(), h.id(), h.baseVersion(), score, h.sign());
        // 先发曲库状态再发结果：界面收到结果时看到的已经是新的署名情况
        sendLibrary(player, h.hand());
        sendResult(player, result);
    }

    /** 服务端线程：取出。成功后重新打开编辑器（会先发曲库状态）。 */
    private static void receiveTake(ServerPlayer player, LibraryTake msg) {
        String problem = LibraryHandler.take(player, hand(msg.offhand()), msg.piece());
        if (problem == null) {
            ScoreEditorOpener.open(player, hand(msg.offhand()));
        } else {
            sendResult(player, ScoreSaveHandler.Result.fail(problem));
        }
    }

    /** 服务端线程：拿掉。成不成都重发曲库状态（不成时客户端的列表多半是旧的）。 */
    private static void receiveRemove(ServerPlayer player, LibraryRemove msg) {
        String problem = LibraryHandler.remove(player, msg.piece());
        sendLibrary(player, hand(msg.offhand()));
        if (problem != null) {
            sendResult(player, ScoreSaveHandler.Result.fail(problem));
        }
    }

    /** 玩家退出：丢掉没拼完的保存分片。 */
    public static void onLoggedOut(UUID playerId) {
        SAVE_RECEIVERS.remove(playerId);
    }
}
