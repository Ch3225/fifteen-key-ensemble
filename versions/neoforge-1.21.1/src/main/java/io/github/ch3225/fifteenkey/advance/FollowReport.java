package io.github.ch3225.fifteenkey.advance;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.follow.FollowRewards;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 跟弹的结算（由 {@code EditorNetwork.register()} 登记；协议 "13" 起）。
 *
 * <pre>
 * follow_report  C→S  title string ≤ 128, notes varint, hit varint, seconds float, flags byte
 *                     （1 = 练习模式，2 = 跟的是音乐盒，4 = 音乐盒调得比原速慢；4 从协议 "14" 起）
 * </pre>
 * 客户端在跟着的声部弹完一遍时发一次，服务端据此发成就和幸运（{@link Achievements#onFollowReport}）。
 * 成就是找乐子的，不防作弊：服务端只做范围检查。
 */
public record FollowReport(String title, int notes, int hit, float seconds, int flags) implements CustomPacketPayload {
    public static final Type<FollowReport> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "follow_report"));
    public static final StreamCodec<FriendlyByteBuf, FollowReport> CODEC =
            StreamCodec.ofMember(FollowReport::encode, FollowReport::decode);

    private static final int MAX_TITLE = 128;
    private static final int PRACTICE = 1;
    private static final int BOX = 2;
    /** 音乐盒调得比原速慢。 */
    private static final int SLOWED = 4;

    @Override
    public Type<FollowReport> type() {
        return TYPE;
    }

    void encode(FriendlyByteBuf buf) {
        buf.writeUtf(title, MAX_TITLE);
        buf.writeVarInt(notes);
        buf.writeVarInt(hit);
        buf.writeFloat(seconds);
        buf.writeByte(flags);
    }

    static FollowReport decode(FriendlyByteBuf buf) {
        return new FollowReport(buf.readUtf(MAX_TITLE), buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readByte());
    }

    FollowSession.Result result() {
        return new FollowSession.Result(title, notes, hit, seconds, (flags & PRACTICE) != 0, (flags & BOX) != 0,
                (flags & SLOWED) != 0);
    }

    /** 由 {@code EditorNetwork.register()} 调用（两端）。 */
    public static void register() {
        Platform.playToServer(TYPE, CODEC, (msg, player) -> Achievements.onFollowReport(player, msg.result()));
    }

    /** 客户端 → 服务端：一遍弹完了。没到“弹完一遍”的门槛时服务端什么都不会发，不用报。 */
    public static void send(FollowSession.Result r) {
        if (!FollowRewards.complete(r)) {
            return;
        }
        String title = r.title() == null ? "" : r.title();
        if (title.length() > MAX_TITLE) {
            title = title.substring(0, MAX_TITLE);
        }
        Platform.sendToServer(new FollowReport(title, r.notes(), r.hit(), (float) r.seconds(),
                (r.practice() ? PRACTICE : 0) | (r.box() ? BOX : 0) | (r.slowed() ? SLOWED : 0)));
    }
}
