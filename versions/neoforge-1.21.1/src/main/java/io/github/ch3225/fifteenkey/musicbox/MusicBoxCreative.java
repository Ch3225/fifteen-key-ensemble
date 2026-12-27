package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 创造模式下对盒子内容的三种操作（决策 #19）：填充乐器、换预置曲、换一个声部的乐器。只在服务端调用，
 * 权限和界面校验在 {@link MusicBoxMenu}。暂存区一概不碰。
 *
 * <p>换下来的东西：凭空能再生成的（预置曲、没有任何附加数据的乐器）直接丢掉，其余还给玩家。</p>
 */
final class MusicBoxCreative {
    private MusicBoxCreative() {
    }

    /** 给每个空着的声部放上它在谱子里设的乐器。 */
    static void fill(MusicBoxBlockEntity be) {
        MusicBoxInventory inv = be.inventory();
        ItemStack score = inv.getItem(MusicBoxRules.SCORE_SLOT);
        boolean changed = false;
        for (int slot = 1; slot <= MusicBoxRules.usableSlots(score); slot++) {
            ItemStack ins = MusicBoxRules.defaultInstrument(score, slot - 1);
            if (inv.getItem(slot).isEmpty() && !ins.isEmpty()) {
                inv.setQuiet(slot, ins);
                changed = true;
            }
        }
        if (changed) {
            inv.setChanged();
        }
    }

    /** 谱子格换成这首预置曲，各声部换成它的默认乐器。预置不存在时什么都不做。 */
    static void pickPreset(MusicBoxBlockEntity be, Player player, String presetId) {
        MinecraftServer server = player.getServer();
        if (server == null || PresetScoreManager.get(presetId) == null) {
            return;
        }
        ItemStack score = new ItemStack(ScoreRegistry.SCORE.get());
        CompoundTag preset = new CompoundTag();
        preset.putString(ScoreItem.KEY_PRESET, presetId);
        ItemNbt.set(score, preset);
        if (!ScoreItem.instantiatePreset(score, server)) {
            return;
        }
        MusicBoxInventory inv = be.inventory();
        ItemStack oldScore = inv.getItem(MusicBoxRules.SCORE_SLOT);
        if (!oldScore.isEmpty() && !isPresetCopy(oldScore, server)) {
            player.getInventory().placeItemBackInInventory(oldScore);
        }
        inv.setQuiet(MusicBoxRules.SCORE_SLOT, score);
        for (int slot = 1; slot <= MusicBoxRules.MAX_PARTS; slot++) {
            replaceInstrument(inv, player, slot, MusicBoxRules.defaultInstrument(score, slot - 1));
        }
        // 全部换完才通知：先换谱子的话，声部变少时旧乐器会被当成多出来的搬进暂存区
        inv.setChanged();
    }

    /** 第 part 个声部（从 0 起）换成编号 instrument 的乐器；-1 = 空。编号或声部无效时什么都不做。 */
    static void pickInstrument(MusicBoxBlockEntity be, Player player, int part, int instrument) {
        MusicBoxInventory inv = be.inventory();
        if (part < 0 || part >= MusicBoxRules.usableSlots(inv.getItem(MusicBoxRules.SCORE_SLOT))) {
            return;
        }
        ItemStack next = ItemStack.EMPTY;
        if (instrument != -1) {
            if (!(MusicMakerInstruments.get(instrument) instanceof Item item)) {
                return;
            }
            next = new ItemStack(item);
        }
        // 选的就是现在这件：不动它（免得改过名的乐器被换成一件普通的）
        if (ItemStack.isSameItem(inv.getItem(part + 1), next)) {
            return;
        }
        replaceInstrument(inv, player, part + 1, next);
        inv.setChanged();
    }

    private static void replaceInstrument(MusicBoxInventory inv, Player player, int slot, ItemStack next) {
        ItemStack old = inv.getItem(slot);
        inv.setQuiet(slot, next);
        if (!old.isEmpty() && !old.getComponentsPatch().isEmpty()) {
            player.getInventory().placeItemBackInInventory(old);
        }
    }

    /** 内容和某一首预置曲相同的总谱（丢掉了也能从列表里再选出来）。原版乐谱、署了名的和读不出来的总谱都不算。 */
    private static boolean isPresetCopy(ItemStack stack, MinecraftServer server) {
        if (!MusicBoxRules.isScore(stack)) {
            return false;
        }
        ScoreItem.ensureStored(stack, server); // 合成后还没进过背包的总谱要先存了才读得到内容
        CompoundTag tag = ItemNbt.get(stack); // ensureStored 之后读
        if (ScoreItem.isSigned(tag)) {
            return false;
        }
        Score score = tag != null && tag.hasUUID(ScoreItem.KEY_ID)
                ? ScoreStorage.get(server).load(tag.getUUID(ScoreItem.KEY_ID)) : null;
        return score != null && PresetScoreManager.summaries().stream()
                .anyMatch(s -> PresetScoreManager.get(s.id()).score().sameMusic(score));
    }
}
