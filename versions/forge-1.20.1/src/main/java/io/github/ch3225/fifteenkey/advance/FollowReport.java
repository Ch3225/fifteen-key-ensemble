package io.github.ch3225.fifteenkey.advance;

import io.github.ch3225.fifteenkey.core.follow.FollowRewards;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.platform.Net;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 跟弹的结算（与编辑器同一个通道 {@code fifteen_key_ensemble:main}，由 {@code EditorNetwork.register()} 注册；协议 "13" 起）。
 *
 * <pre>
 * 40 FollowReport  C→S  title string ≤ 128, notes varint, hit varint, seconds float, flags byte（1 = 练习模式，2 = 跟的是音乐盒，
 *                       4 = 音乐盒调得比原速慢，协议 "14" 起）
 * </pre>
 * 客户端在跟着的声部弹完一遍时发一次，服务端据此发成就和幸运（{@link Achievements#onFollowReport}）。
 * 成就是找乐子的，不防作弊：服务端只做范围检查。
 */
public record FollowReport(String title, int notes, int hit, float seconds, int flags) {
    private static final int MAX_TITLE = 128;
    private static final int PRACTICE = 1;
    private static final int BOX = 2;
    private static final int SLOWED = 4;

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

    /** 由 {@code EditorNetwork.register()} 调用（两端），消息编号 40。 */
    public static void register() {
        Net.serverbound(40, FollowReport.class, FollowReport::encode, FollowReport::decode,
                (player, msg) -> Achievements.onFollowReport(player, msg.result()));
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
        Net.sendToServer(new FollowReport(title, r.notes(), r.hit(), (float) r.seconds(),
                (r.practice() ? PRACTICE : 0) | (r.box() ? BOX : 0) | (r.slowed() ? SLOWED : 0)));
    }
}
