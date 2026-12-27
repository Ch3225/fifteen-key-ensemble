package io.github.ch3225.fifteenkey.play;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 播放用的消息（与编辑器同一个通道 {@code fifteen_key_ensemble:main}，由 {@link EditorNetwork#register()} 在编辑器消息之后注册，
 * 协议版本因此改成 "2"）。客户端处理只在 lambda 里转给 {@link PlaybackClient}，专用服务器上不会加载客户端类。
 *
 * <pre>
 * 3 PlayStart    S→C  source（{@link PlaybackSource}：kind byte, dimension ResourceLocation, value long）,
 *                     scoreId UUID, version varint, instrumentOfPart varint[]（≤ 256 个，-1 = 不演奏）, elapsedTicks varlong,
 *                     loopTicks varlong（0 = 不循环；协议 "5" 起）,
 *                     mix（声部数 varint，每个声部 音量 byte 0–100、开关 byte；协议 "7" 起）,
 *                     tempo varint（0 = 原速；协议 "14" 起）
 * 4 PlayStop     S→C  source
 * 10 PlayLoop    S→C  source, loopTicks varlong（播放中改循环设置；协议 "5" 起）
 * 11 PlayMix     S→C  source, mix（播放中改各声部音量 / 开关；协议 "7" 起）
 * 5 ScoreRequest C→S  scoreId UUID, version varint
 * 6 ScoreData    S→C  scoreId UUID, version varint, 分片（transferId, index, count, totalLength: varint; data: byte[] ≤ 30000）
 * </pre>
 * ScoreData 的内容与编辑器相同：{@code ScorePayload} 的压缩 NBT，按 {@link ChunkedTransfer} 切片，头信息每片都带。
 */
public final class PlaybackNetwork {
    /** instrumentOfPart 的最大长度（界面最多 18 个乐器格，这里留余量）。 */
    public static final int MAX_PARTS = 256;

    private static final AtomicInteger NEXT_TRANSFER = new AtomicInteger(1);

    private PlaybackNetwork() {
    }

    // ======================= 消息 =======================

    /**
     * S→C：开始（或接着）播放。elapsedTicks = 服务端发这条消息时已经播了多少个服务端 tick（循环时不折回，客户端自己按 loopTicks 折）。
     * loopTicks &gt; 0 = 循环，一遍的长度（服务端 tick；客户端用 loopTicks / 20 秒，与服务端同一个整数）；0 = 不循环。
     * tempo = 播放速度：开头的 BPM，0 = 谱子自己的速度。elapsedTicks、loopTicks 都是照这个速度算的；总谱照发原谱，客户端自己套速度。
     */
    public record PlayStart(PlaybackSource source, UUID scoreId, int version, int[] instrumentOfPart, long elapsedTicks,
                            long loopTicks, PartMix mix, int tempo) implements CustomPacketPayload {
        public static final Type<PlayStart> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "play_start"));
        public static final StreamCodec<FriendlyByteBuf, PlayStart> CODEC =
                StreamCodec.ofMember(PlayStart::encode, PlayStart::decode);

        @Override
        public Type<PlayStart> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            source.write(buf);
            buf.writeUUID(scoreId);
            buf.writeVarInt(version);
            buf.writeVarIntArray(instrumentOfPart);
            buf.writeVarLong(elapsedTicks);
            buf.writeVarLong(loopTicks);
            writeMix(buf, mix);
            buf.writeVarInt(tempo);
        }

        static PlayStart decode(FriendlyByteBuf buf) {
            return new PlayStart(PlaybackSource.read(buf), buf.readUUID(), buf.readVarInt(),
                    buf.readVarIntArray(MAX_PARTS), buf.readVarLong(), buf.readVarLong(), readMix(buf),
                    buf.readVarInt());
        }
    }

    /**
     * S→C：播放中改变各声部的音量 / 开关（协议 "7" 起）。客户端从下一个音起用新值；关掉的声部立刻松开正在响的音。
     */
    public record PlayMix(PlaybackSource source, PartMix mix) implements CustomPacketPayload {
        public static final Type<PlayMix> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "play_mix"));
        public static final StreamCodec<FriendlyByteBuf, PlayMix> CODEC =
                StreamCodec.ofMember(PlayMix::encode, PlayMix::decode);

        @Override
        public Type<PlayMix> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            source.write(buf);
            writeMix(buf, mix);
        }

        static PlayMix decode(FriendlyByteBuf buf) {
            return new PlayMix(PlaybackSource.read(buf), readMix(buf));
        }
    }

    /** 混音设置的字节格式：声部数 varint（≤ {@link #MAX_PARTS}），然后每个声部 音量 byte（0–100）、开关 byte（0 / 1）。 */
    static void writeMix(FriendlyByteBuf buf, PartMix mix) {
        int n = Math.min(mix.size(), MAX_PARTS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeByte(mix.volumePercent(i));
            buf.writeByte(mix.enabled(i) ? 1 : 0);
        }
    }

    static PartMix readMix(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_PARTS) {
            throw new io.netty.handler.codec.DecoderException("part mix too long: " + n);
        }
        int[] volumes = new int[n];
        boolean[] enabled = new boolean[n];
        for (int i = 0; i < n; i++) {
            volumes[i] = buf.readByte();
            enabled[i] = buf.readByte() != 0;
        }
        return new PartMix(volumes, enabled);
    }

    /**
     * S→C：播放中改变循环设置，不打断正在响的音。loopTicks &gt; 0 = 改成循环（一遍的长度），0 = 改成不循环（把当前这一遍放完）。
     * 客户端把自己的时钟折回到当前这一遍之内（服务端同样折回自己的进度），所以两边仍然对齐。
     */
    public record PlayLoop(PlaybackSource source, long loopTicks) implements CustomPacketPayload {
        public static final Type<PlayLoop> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "play_loop"));
        public static final StreamCodec<FriendlyByteBuf, PlayLoop> CODEC =
                StreamCodec.ofMember(PlayLoop::encode, PlayLoop::decode);

        @Override
        public Type<PlayLoop> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            source.write(buf);
            buf.writeVarLong(loopTicks);
        }

        static PlayLoop decode(FriendlyByteBuf buf) {
            return new PlayLoop(PlaybackSource.read(buf), buf.readVarLong());
        }
    }

    /** S→C：停止。 */
    public record PlayStop(PlaybackSource source) implements CustomPacketPayload {
        public static final Type<PlayStop> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "play_stop"));
        public static final StreamCodec<FriendlyByteBuf, PlayStop> CODEC =
                StreamCodec.ofMember(PlayStop::encode, PlayStop::decode);

        @Override
        public Type<PlayStop> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            source.write(buf);
        }

        static PlayStop decode(FriendlyByteBuf buf) {
            return new PlayStop(PlaybackSource.read(buf));
        }
    }

    /** C→S：要一份总谱。 */
    public record ScoreRequest(UUID scoreId, int version) implements CustomPacketPayload {
        public static final Type<ScoreRequest> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "score_request"));
        public static final StreamCodec<FriendlyByteBuf, ScoreRequest> CODEC =
                StreamCodec.ofMember(ScoreRequest::encode, ScoreRequest::decode);

        @Override
        public Type<ScoreRequest> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeUUID(scoreId);
            buf.writeVarInt(version);
        }

        static ScoreRequest decode(FriendlyByteBuf buf) {
            return new ScoreRequest(buf.readUUID(), buf.readVarInt());
        }
    }

    /** S→C：总谱的一个分片。 */
    public record ScoreData(UUID scoreId, int version, ChunkedTransfer.Chunk chunk) implements CustomPacketPayload {
        public static final Type<ScoreData> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "score_data"));
        public static final StreamCodec<FriendlyByteBuf, ScoreData> CODEC =
                StreamCodec.ofMember(ScoreData::encode, ScoreData::decode);

        @Override
        public Type<ScoreData> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeUUID(scoreId);
            buf.writeVarInt(version);
            buf.writeVarInt(chunk.transferId());
            buf.writeVarInt(chunk.index());
            buf.writeVarInt(chunk.count());
            buf.writeVarInt(chunk.totalLength());
            buf.writeByteArray(chunk.data());
        }

        static ScoreData decode(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            int ver = buf.readVarInt();
            return new ScoreData(id, ver, new ChunkedTransfer.Chunk(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readByteArray(ChunkedTransfer.MAX_CHUNK)));
        }
    }

    // ======================= 注册 =======================

    /** 由 {@link EditorNetwork#register()} 调用（两端）。 */
    public static void register() {
        Platform.playToClient(PlayStart.TYPE, PlayStart.CODEC, msg -> PlaybackClient.onPlayStart(msg));
        Platform.playToClient(PlayStop.TYPE, PlayStop.CODEC, msg -> PlaybackClient.onPlayStop(msg));
        Platform.playToServer(ScoreRequest.TYPE, ScoreRequest.CODEC,
                (msg, player) -> PlaybackServer.onScoreRequest(player, msg.scoreId(), msg.version()));
        Platform.playToClient(ScoreData.TYPE, ScoreData.CODEC, msg -> PlaybackClient.onScoreData(msg));
        Platform.playToClient(PlayLoop.TYPE, PlayLoop.CODEC, msg -> PlaybackClient.onPlayLoop(msg));
        Platform.playToClient(PlayMix.TYPE, PlayMix.CODEC, msg -> PlaybackClient.onPlayMix(msg));
    }

    // ======================= 发送 =======================

    static void send(ServerPlayer player, CustomPacketPayload msg) {
        Platform.sendToPlayer(player, msg);
    }

    /** 发给跟踪这个实体的玩家和它自己。 */
    static void sendToTracking(Entity entity, CustomPacketPayload msg) {
        Platform.sendToTrackingEntityAndSelf(entity, msg);
    }

    /** 服务端 → 一个玩家：总谱（压缩字节）。 */
    static void sendScore(ServerPlayer player, UUID id, int version, byte[] bytes) {
        for (ChunkedTransfer.Chunk c : ChunkedTransfer.split(NEXT_TRANSFER.getAndIncrement(), bytes)) {
            Platform.sendToPlayer(player, new ScoreData(id, version, c));
        }
    }

    /** 客户端 → 服务端：要总谱。 */
    public static void sendRequest(UUID id, int version) {
        Platform.sendToServer(new ScoreRequest(id, version));
    }
}
