package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.score.client.PresetScoreClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * 预置总谱列表的同步消息（与编辑器同一个通道 {@code fifteen_key_ensemble:main}，由 {@code EditorNetwork.register()} 注册，消息编号 20）。
 *
 * <pre>
 * 20 PresetList  S→C  数量 varint（≤ 256），每个：id string ≤ 128, title string ≤ 256, author string ≤ 256,
 *                     work string ≤ 256, reference string ≤ 256（曲目来源，协议 "10" 起）,
 *                     声部数 varint（≤ 64），每个声部：name string ≤ 256, instrument（物品 id）string ≤ 128
 * </pre>
 * 登录和 {@code /reload}（{@code OnDatapackSyncEvent}）时发；超过上限的预置和声部被截掉。
 */
public final class PresetNetwork {
    public static final int MAX_PRESETS = 256;
    public static final int MAX_PARTS = 64;
    private static final int MAX_ID = 128;
    private static final int MAX_TEXT = 256;

    private PresetNetwork() {
    }

    /** S→C：预置概要列表。 */
    public record PresetList(List<PresetScores.Summary> presets) implements CustomPacketPayload {
        public static final Type<PresetList> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "preset_list"));
        public static final StreamCodec<FriendlyByteBuf, PresetList> CODEC =
                StreamCodec.ofMember(PresetList::encode, PresetList::decode);

        @Override
        public Type<PresetList> type() {
            return TYPE;
        }

        void encode(FriendlyByteBuf buf) {
            int n = Math.min(presets.size(), MAX_PRESETS);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                PresetScores.Summary s = presets.get(i);
                buf.writeUtf(clip(s.id(), MAX_ID), MAX_ID);
                buf.writeUtf(clip(s.title(), MAX_TEXT), MAX_TEXT);
                buf.writeUtf(clip(s.author(), MAX_TEXT), MAX_TEXT);
                buf.writeUtf(clip(s.credit().work(), MAX_TEXT), MAX_TEXT);
                buf.writeUtf(clip(s.credit().reference(), MAX_TEXT), MAX_TEXT);
                int pn = Math.min(s.parts().size(), MAX_PARTS);
                buf.writeVarInt(pn);
                for (int j = 0; j < pn; j++) {
                    PresetScores.PartSummary p = s.parts().get(j);
                    buf.writeUtf(clip(p.name(), MAX_TEXT), MAX_TEXT);
                    buf.writeUtf(clip(p.instrument(), MAX_ID), MAX_ID);
                }
            }
        }

        static PresetList decode(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_PRESETS) {
                throw new IllegalArgumentException("Too many presets: " + n);
            }
            List<PresetScores.Summary> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String id = buf.readUtf(MAX_ID);
                String title = buf.readUtf(MAX_TEXT);
                String author = buf.readUtf(MAX_TEXT);
                PresetScores.Credit credit = new PresetScores.Credit(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT));
                int pn = buf.readVarInt();
                if (pn < 0 || pn > MAX_PARTS) {
                    throw new IllegalArgumentException("Too many preset parts: " + pn);
                }
                List<PresetScores.PartSummary> parts = new ArrayList<>(pn);
                for (int j = 0; j < pn; j++) {
                    parts.add(new PresetScores.PartSummary(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_ID)));
                }
                list.add(new PresetScores.Summary(id, title, author, credit, parts));
            }
            return new PresetList(List.copyOf(list));
        }
    }

    private static String clip(String s, int max) {
        String v = s == null ? "" : s;
        return v.length() <= max ? v : v.substring(0, max);
    }

    /** 由 EditorNetwork.register() 调用（两端）。 */
    public static void register() {
        Platform.playToClient(PresetList.TYPE, PresetList.CODEC, msg -> PresetScoreClient.onList(msg.presets()));
    }

    static void send(ServerPlayer player, List<PresetScores.Summary> list) {
        Platform.sendToPlayer(player, new PresetList(list));
    }
}
