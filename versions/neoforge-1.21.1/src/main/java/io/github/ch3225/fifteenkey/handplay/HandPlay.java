package io.github.ch3225.fifteenkey.handplay;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 手里拿着什么（两端相同，只看物品）。
 *
 * <p>以前这里拦下“主手乐器 + 副手总谱”的右键去自动演奏；现在不拦了（决策 #15：玩家自己在十五键界面里弹）。
 * 右键走 Music Maker 自己的 {@code ItemInstrument.use}：副手不是它的乐谱时打开乐器界面（→ 十五键界面），
 * 主手的使用返回 SUCCESS，所以副手总谱的 {@code use}（打开编辑器）不运行；副手是它的乐谱时仍自动演奏。</p>
 */
public final class HandPlay {
    private HandPlay() {
    }

    /** 主手物品对应的乐器编号；不是乐器时 −1。 */
    public static int heldInstrument(Player player) {
        return MusicMakerInstruments.idOf(player.getMainHandItem().getItem());
    }

    /** 副手是已存储、至少一个声部的总谱时返回它的 id，否则 null。 */
    public static @Nullable UUID offhandScoreId(Player player) {
        return scoreIdOf(player.getOffhandItem());
    }

    /** 物品是已存储、至少一个声部的总谱时返回它的 id，否则 null。 */
    public static @Nullable UUID scoreIdOf(ItemStack stack) {
        if (!(stack.getItem() instanceof ScoreItem)) {
            return null;
        }
        CompoundTag tag = ItemNbt.get(stack);
        if (tag == null || !tag.hasUUID(ScoreItem.KEY_ID) || ScoreItem.parts(tag).isEmpty()) {
            return null;
        }
        return tag.getUUID(ScoreItem.KEY_ID);
    }
}
