package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.platform.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Consumer;

/**
 * 合奏音乐盒界面用的消息（与编辑器同一个通道 {@code fifteen_key_ensemble:main}，由 {@code EditorNetwork.register()} 注册；协议 "7" 起）。
 *
 * <pre>
 * 30 SetMix          C→S  containerId varint, part byte（0..17）, volume byte（-1 = 不改，0..100）, enabled byte（0 关 / 1 开 / 2 不改）
 * 31 PickPreset      C→S  containerId varint, presetId string ≤ 128
 * 32 PickInstrument  C→S  containerId varint, part byte（0..17）, instrument byte（乐器编号，-1 = 空）
 * 33 Seek            C→S  containerId varint, measure varint（第几小节，从 0 起）
 * </pre>
 * 服务端只认玩家当前打开的、编号相同的合奏音乐盒界面，并且界面仍然有效（{@link MusicBoxMenu#stillValid}，距离等）。
 */
public final class MusicBoxNetwork {
    /** enabled 字段的取值：不改。 */
    public static final int KEEP = 2;

    private MusicBoxNetwork() {
    }

    /** C→S：改一个声部的音量 / 开关。 */
    public record SetMix(int containerId, int part, int volume, int enabled) {
        void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(containerId);
            buf.writeByte(part);
            buf.writeByte(volume);
            buf.writeByte(enabled);
        }

        static SetMix decode(FriendlyByteBuf buf) {
            return new SetMix(buf.readVarInt(), buf.readByte(), buf.readByte(), buf.readByte());
        }
    }

    /** C→S：创造模式下把谱子换成一首预置曲。 */
    public record PickPreset(int containerId, String presetId) {
        private static final int MAX_ID = 128;

        void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(containerId);
            buf.writeUtf(presetId, MAX_ID);
        }

        static PickPreset decode(FriendlyByteBuf buf) {
            return new PickPreset(buf.readVarInt(), buf.readUtf(MAX_ID));
        }
    }

    /** C→S：创造模式下换一个声部的乐器。 */
    public record PickInstrument(int containerId, int part, int instrument) {
        void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(containerId);
            buf.writeByte(part);
            buf.writeByte(instrument);
        }

        static PickInstrument decode(FriendlyByteBuf buf) {
            return new PickInstrument(buf.readVarInt(), buf.readByte(), buf.readByte());
        }
    }

    /** C→S：跳到第几小节（从 0 起）。 */
    public record Seek(int containerId, int measure) {
        void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(containerId);
            buf.writeVarInt(measure);
        }

        static Seek decode(FriendlyByteBuf buf) {
            return new Seek(buf.readVarInt(), buf.readVarInt());
        }
    }

    /** 由 {@code EditorNetwork.register()} 调用（两端），消息编号 30–33。 */
    public static void register() {
        Net.serverbound(30, SetMix.class, SetMix::encode, SetMix::decode, MusicBoxNetwork::handleSetMix);
        Net.serverbound(31, PickPreset.class, PickPreset::encode, PickPreset::decode, MusicBoxNetwork::handlePickPreset);
        Net.serverbound(32, PickInstrument.class, PickInstrument::encode, PickInstrument::decode,
                MusicBoxNetwork::handlePickInstrument);
        Net.serverbound(33, Seek.class, Seek::encode, Seek::decode, MusicBoxNetwork::handleSeek);
    }

    /** 客户端 → 服务端：改音量（volume 0..100，-1 = 不改）和 / 或开关（enabled 0 / 1，{@link #KEEP} = 不改）。 */
    public static void sendMix(int containerId, int part, int volume, int enabled) {
        Net.sendToServer(new SetMix(containerId, part, volume, enabled));
    }

    public static void sendPickPreset(int containerId, String presetId) {
        Net.sendToServer(new PickPreset(containerId, presetId));
    }

    public static void sendPickInstrument(int containerId, int part, int instrument) {
        Net.sendToServer(new PickInstrument(containerId, part, instrument));
    }

    public static void sendSeek(int containerId, int measure) {
        Net.sendToServer(new Seek(containerId, measure));
    }

    private static void handleSeek(ServerPlayer player, Seek msg) {
        onOpenMenu(player, msg.containerId(), menu -> menu.seek(msg.measure()));
    }

    private static void handleSetMix(ServerPlayer player, SetMix msg) {
        onOpenMenu(player, msg.containerId(), menu -> menu.applyMix(msg.part(), msg.volume(), msg.enabled()));
    }

    private static void handlePickPreset(ServerPlayer player, PickPreset msg) {
        onOpenMenu(player, msg.containerId(), menu -> menu.pickPreset(player, msg.presetId()));
    }

    private static void handlePickInstrument(ServerPlayer player, PickInstrument msg) {
        onOpenMenu(player, msg.containerId(), menu -> menu.pickInstrument(player, msg.part(), msg.instrument()));
    }

    /** 在服务端线程上对发送者当前打开的、编号相同且仍然有效的音乐盒界面做事。 */
    private static void onOpenMenu(ServerPlayer player, int containerId, Consumer<MusicBoxMenu> action) {
        if (player.containerMenu instanceof MusicBoxMenu menu && menu.containerId == containerId
                && menu.stillValid(player)) {
            action.accept(menu);
        }
    }
}
