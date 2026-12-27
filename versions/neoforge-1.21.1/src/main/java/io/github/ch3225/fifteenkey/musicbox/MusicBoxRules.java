package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.score.MusicSheets;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 合奏音乐盒的格子规则（两端共用，只看物品本身，不碰世界）。
 *
 * <p>格子：0 = 总谱或已写的原版乐谱；1..18 = 乐器格，第 i 格演奏第 i 个声部。
 * 能用的乐器格数：总谱 = 声部数（最多 18），已写原版乐谱 = 1，其它（包括空）= 0。</p>
 */
public final class MusicBoxRules {
    /** 谱子格。 */
    public static final int SCORE_SLOT = 0;
    /** 乐器格最多几个（界面上两行，每行 9 个）。 */
    public static final int MAX_PARTS = 18;
    /** 方块里的格子总数。 */
    public static final int SLOT_COUNT = 1 + MAX_PARTS;

    private MusicBoxRules() {
    }

    /** 至少有一个声部的总谱。 */
    public static boolean isScore(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ScoreRegistry.SCORE.get()) && !ScoreItem.parts(ItemNbt.get(stack)).isEmpty();
    }

    /** 谱子格能放：有声部的总谱，或已写的原版乐谱（空白乐谱、空白总谱不行）。 */
    public static boolean acceptsInScoreSlot(ItemStack stack) {
        return isScore(stack) || MusicSheets.isWritten(stack);
    }

    /** 物品对应的 Music Maker 乐器编号；不是乐器时 -1。 */
    public static int instrumentId(ItemStack stack) {
        return stack.isEmpty() ? -1 : MusicMakerInstruments.idOf(stack.getItem());
    }

    public static boolean isInstrument(ItemStack stack) {
        return instrumentId(stack) >= 0;
    }

    /** 谱子格里放着这个物品时有几个乐器格能用。 */
    public static int usableSlots(ItemStack score) {
        if (isScore(score)) {
            return Math.min(MAX_PARTS, ScoreItem.parts(ItemNbt.get(score)).size());
        }
        return MusicSheets.isWritten(score) ? 1 : 0;
    }

    /** 声部数（总谱的全部声部，可能超过 18；原版乐谱 1；其它 0）。 */
    public static int partCount(ItemStack score) {
        if (isScore(score)) {
            return ScoreItem.parts(ItemNbt.get(score)).size();
        }
        return MusicSheets.isWritten(score) ? 1 : 0;
    }

    /** 声部的名字（可能为空）和编辑器里给它设的乐器（-1 = 没有）。 */
    public record PartInfo(String name, int instrument) {
    }

    /** 第 part 个声部（从 0 起）的信息；没有这个声部时 null。 */
    public static @Nullable PartInfo partInfo(ItemStack score, int part) {
        if (part < 0) {
            return null;
        }
        if (isScore(score)) {
            ListTag parts = ScoreItem.parts(ItemNbt.get(score));
            if (part >= parts.size()) {
                return null;
            }
            CompoundTag p = parts.getCompound(part);
            int ins = ScoreItem.isBlankPart(p) ? -1 : p.getInt(ScoreItem.PART_INS);
            return new PartInfo(p.getString(ScoreItem.PART_NAME), ins);
        }
        if (part == 0 && MusicSheets.isWritten(score)) {
            CompoundTag tag = MusicSheets.tag(score); // 已写乐谱，一定非空
            return new PartInfo(tag.getString(MusicSheets.KEY_TITLE), MusicSheets.prevInstrument(tag));
        }
        return null;
    }

    /** 第 part 个声部（从 0 起）在编辑器里设的那件乐器（新的一件）；没有时为空。 */
    public static ItemStack defaultInstrument(ItemStack score, int part) {
        PartInfo info = partInfo(score, part);
        return info != null && MusicMakerInstruments.get(info.instrument()) instanceof Item item
                ? new ItemStack(item) : ItemStack.EMPTY;
    }

    /** 有没有空着的、能用的、且有默认乐器的乐器格（“填充乐器”按钮可不可点）。 */
    public static boolean canFill(Container box) {
        ItemStack score = box.getItem(SCORE_SLOT);
        for (int slot = 1; slot <= usableSlots(score); slot++) {
            if (box.getItem(slot).isEmpty() && !defaultInstrument(score, slot - 1).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 每个声部用哪件乐器：长度 = 声部数，第 i 个 = 第 i+1 格里乐器的编号，空格 / 不是乐器 / 超过 18 的声部 = -1（不演奏）。
     * 同一件乐器出现在几个格里就在几个声部里演奏。
     */
    public static int[] instrumentsOfParts(Container box) {
        int n = partCount(box.getItem(SCORE_SLOT));
        int[] ins = new int[n];
        for (int i = 0; i < n; i++) {
            ins[i] = i < MAX_PARTS ? instrumentId(box.getItem(1 + i)) : -1;
        }
        return ins;
    }

    /** 有没有可以播放的：谱子格合格，且至少一个能用的乐器格里有乐器。 */
    public static boolean hasSomethingToPlay(Container box) {
        for (int id : instrumentsOfParts(box)) {
            if (id >= 0) {
                return true;
            }
        }
        return false;
    }
}
