package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * 拆分总谱：总谱 + 一张空白原版乐谱 → 取回最后一个声部的原版乐谱（src 原样拷贝；
 * 最后一个声部是空白乐谱的声部（blank 标记）时取回一张没有 NBT 的空白乐谱）。
 * 空白乐谱被消耗；总谱留在合成格里、少一个声部；只剩一个声部时总谱用完。
 *
 * <p>matches / assemble 是合成格内容的纯函数。服务端存储的更新在 {@link #getRemainingItems} 里，
 * 且只在服务端线程上进行（单人游戏时客户端线程也能拿到服务器对象，所以要检查 isSameThread）。</p>
 */
public class ScoreSplitRecipe extends CustomRecipe {
    public ScoreSplitRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    /** 合成格里总谱的下标；不符合配方时返回 -1。 */
    private static int scoreSlot(CraftingContainer inv) {
        int score = -1;
        int blank = -1;
        int count = 0;
        Item scoreItem = ScoreRegistry.SCORE.get();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            count++;
            if (count > 2) {
                return -1;
            }
            if (stack.is(scoreItem)) {
                score = i;
            } else if (MusicSheets.isBlank(stack)) {
                blank = i;
            } else {
                return -1;
            }
        }
        if (count != 2 || score < 0 || blank < 0) {
            return -1;
        }
        ListTag parts = ScoreItem.parts(inv.getItem(score).getTag());
        if (parts.isEmpty()) {
            return -1;
        }
        CompoundTag last = parts.getCompound(parts.size() - 1);
        // 最后一个声部要么有 src（取回原乐谱），要么是空白乐谱的声部（取回空白乐谱）
        if (!last.contains(ScoreItem.PART_SRC, Tag.TAG_COMPOUND) && !ScoreItem.isBlankPart(last)) {
            return -1;
        }
        return score;
    }

    @Override
    public boolean matches(CraftingContainer inv, Level level) {
        return scoreSlot(inv) >= 0;
    }

    @Override
    public ItemStack assemble(CraftingContainer inv, RegistryAccess access) {
        int slot = scoreSlot(inv);
        Item sheet = MusicSheets.sheetItem();
        if (slot < 0 || sheet == null) {
            return ItemStack.EMPTY;
        }
        ListTag parts = ScoreItem.parts(inv.getItem(slot).getTag());
        CompoundTag last = parts.getCompound(parts.size() - 1);
        ItemStack out = new ItemStack(sheet);
        if (last.contains(ScoreItem.PART_SRC, Tag.TAG_COMPOUND)) {
            out.setTag(last.getCompound(ScoreItem.PART_SRC).copy());
        } // 否则是空白乐谱的声部：结果完全没有 NBT（满足 MusicSheets.isBlank）
        return out;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer inv) {
        NonNullList<ItemStack> out = NonNullList.withSize(inv.getContainerSize(), ItemStack.EMPTY);
        int slot = scoreSlot(inv);
        if (slot < 0) {
            return out;
        }
        ItemStack original = inv.getItem(slot);
        ItemStack remaining = original.copy(); // copy() 会深拷贝 NBT，不改动合成格里的物品
        remaining.setCount(1);
        ListTag parts = ScoreItem.parts(remaining.getTag());
        parts.remove(parts.size() - 1);
        boolean usedUp = parts.isEmpty();
        if (!usedUp) {
            out.set(slot, remaining);
        }
        MinecraftServer server = Platform.currentServer();
        if (server != null && server.isSameThread()) {
            ScoreItem.splitStored(original, usedUp ? null : remaining, server);
        }
        return out;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ScoreRegistry.SPLIT.get();
    }
}
