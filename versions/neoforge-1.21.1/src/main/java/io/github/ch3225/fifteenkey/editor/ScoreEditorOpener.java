package io.github.ch3225.fifteenkey.editor;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 服务端：右键总谱时准备要编辑的乐谱并发给客户端（只在服务端线程调用）。 */
public final class ScoreEditorOpener {
    public static final String MSG_LOAD_FAILED = "fifteen_key_ensemble.editor.error.load_failed";
    public static final String MSG_TOO_LARGE = "fifteen_key_ensemble.editor.error.too_large";

    /**
     * 要打开的乐谱。
     *
     * @param id      总谱 id；空白总谱（还没存过）为 null
     * @param version 内容版本；空白总谱为 0
     */
    public record Prepared(@Nullable UUID id, int version, Score score) {
    }

    private ScoreEditorOpener() {
    }

    /**
     * 准备要编辑的乐谱：有声部但没 id 的先 {@link ScoreItem#ensureStored}；有 id 的从存储读；
     * 空白总谱（没有声部）用默认乐谱（不存盘）。读不出来时返回 null。
     */
    public static @Nullable Prepared prepare(ItemStack stack, MinecraftServer server) {
        CompoundTag tag = ItemNbt.get(stack); // 副本：ensureStored 之后要重新读
        if (tag != null && ScoreItem.isPresetStack(tag)) {
            // 创造栏的预置物品：先实例化成独立的总谱；预置不存在时什么都不创建
            ScoreItem.ensureStored(stack, server);
            tag = ItemNbt.get(stack);
            if (tag == null || ScoreItem.isPresetStack(tag)) {
                return null;
            }
        }
        if (tag == null || ScoreItem.parts(tag).isEmpty()) {
            return new Prepared(null, 0, EditorDefaults.blankScore());
        }
        if (!tag.hasUUID(ScoreItem.KEY_ID)) {
            ScoreItem.ensureStored(stack, server);
            tag = ItemNbt.get(stack);
        }
        if (tag == null || !tag.hasUUID(ScoreItem.KEY_ID)) {
            return null;
        }
        UUID id = tag.getUUID(ScoreItem.KEY_ID);
        Score score = ScoreStorage.get(server).load(id);
        if (score == null) {
            return null;
        }
        return new Prepared(id, score.meta().version(), score);
    }

    /** 准备并发送（曲库状态在打开消息之前）；失败时在动作栏提示玩家，不打开。 */
    public static void open(ServerPlayer player, InteractionHand hand) {
        ScoreSaveHandler.editorOpened(player); // 新的一次编辑
        Prepared p = prepare(player.getItemInHand(hand), player.getServer());
        if (p == null) {
            player.displayClientMessage(Component.translatable(MSG_LOAD_FAILED), true);
            return;
        }
        EditorNetwork.sendLibrary(player, hand);
        if (!EditorNetwork.sendOpen(player, hand, p.id(), p.version(), p.score())) {
            player.displayClientMessage(Component.translatable(MSG_TOO_LARGE), true);
        }
    }
}
