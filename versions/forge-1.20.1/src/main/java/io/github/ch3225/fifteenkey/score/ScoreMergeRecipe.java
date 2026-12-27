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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * 合成总谱：一本书 + 1~8 张原版乐谱（无序；已写的 bps 必须相同，空白的也可以）→ 一张总谱。
 * 每张乐谱按合成格下标顺序成为一个声部，已写乐谱的 src 保存乐谱物品的完整 NBT；空白乐谱成为带 blank 标记、没有 src 的空声部。
 *
 * <p>加声部：合成格里还可以放恰好一张总谱（一本书 + 一张总谱 + 1~7 张乐谱）：新乐谱按格子顺序接在原有声部之后，
 * 结果是一张新的总谱（去掉 id / ver / 各声部的 notes，之后按 src 重新存成新 id）；旧总谱的存储文件在取出时删除（署了名的在曲库里，不删）。</p>
 *
 * <p>matches / assemble 只看合成格内容（纯函数：不访问服务器、不写存储，客户端与服务端结果相同），
 * 因为 JEI、自动合成等别的 mod 会在任何地方调用它们。内容存到服务端在
 * {@link ScoreItem#onCraftedBy} / {@link ScoreItem#inventoryTick} 里进行；
 * 加声部时删除旧文件在 {@link #getRemainingItems} 里（只在服务端线程）。</p>
 */
public class ScoreMergeRecipe extends CustomRecipe {
    /** 一次最多合成的原版乐谱张数。 */
    public static final int MAX_SHEETS = 8;

    public ScoreMergeRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    /**
     * 合成格里的乐谱（按下标顺序）、可能有的总谱与结果的 bps；不符合配方时返回 null。
     * 空白乐谱（没有 NBT）在 sheets 里用 null 表示。
     */
    private static Input read(CraftingContainer inv) {
        int books = 0;
        List<CompoundTag> sheets = new ArrayList<>();
        ItemStack score = null;
        int scores = 0;
        Item scoreItem = ScoreRegistry.SCORE.get();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.is(Items.BOOK)) {
                books++;
            } else if (stack.is(scoreItem)) {
                scores++;
                score = stack;
            } else if (MusicSheets.isWritten(stack)) {
                sheets.add(stack.getTag());
            } else if (MusicSheets.isBlank(stack)) {
                sheets.add(null);
            } else {
                return null; // 有 NBT 但没有 id 的乐谱、或别的物品
            }
        }
        if (scores > 1) {
            return null;
        }
        int max = score == null ? MAX_SHEETS : MAX_SHEETS - 1;
        if (books != 1 || sheets.isEmpty() || sheets.size() > max) {
            return null;
        }
        int bps;
        if (score == null) {
            // 所有已写乐谱的 bps 必须相同；空白乐谱不参与；全是空白时用默认值
            bps = MusicSheets.DEFAULT_BPS;
            boolean first = true;
            for (CompoundTag t : sheets) {
                if (t == null) {
                    continue;
                }
                int b = MusicSheets.bps(t);
                if (first) {
                    bps = b;
                    first = false;
                } else if (b != bps) {
                    return null;
                }
            }
        } else {
            CompoundTag st = score.getTag();
            ListTag parts = ScoreItem.parts(st);
            if (parts.isEmpty()) {
                return null; // 空白总谱
            }
            boolean hasSrc = false;
            for (int i = 0; i < parts.size(); i++) {
                CompoundTag p = parts.getCompound(i);
                if (p.contains(ScoreItem.PART_SRC, Tag.TAG_COMPOUND)) {
                    hasSrc = true;
                } else if (!ScoreItem.isBlankPart(p)) {
                    // 既没有 src 也不是空白声部（以后有了编辑器，改过的声部会是这样）：现在不支持往里加声部
                    return null;
                }
            }
            bps = st.getInt(ScoreItem.KEY_BPS);
            if (hasSrc) {
                // 已有带原乐谱的声部：新的已写乐谱必须与总谱的 bps 相同
                for (CompoundTag t : sheets) {
                    if (t != null && MusicSheets.bps(t) != bps) {
                        return null;
                    }
                }
            } else {
                // 原有声部全是空白：新的已写乐谱之间 bps 相同，结果的 bps 取它；没有已写的就保持原值
                boolean first = true;
                int shared = bps;
                for (CompoundTag t : sheets) {
                    if (t == null) {
                        continue;
                    }
                    int b = MusicSheets.bps(t);
                    if (first) {
                        shared = b;
                        first = false;
                    } else if (b != shared) {
                        return null;
                    }
                }
                bps = shared;
            }
        }
        // Music Maker 自己把 bps 限制在 1..50；超出范围的坏数据无法换算，不接受
        if (bps < 1 || bps > 50) {
            return null;
        }
        return new Input(sheets, score, bps);
    }

    /** sheets 里的 null 表示空白乐谱；score 为 null 表示不是加声部。 */
    private record Input(List<CompoundTag> sheets, ItemStack score, int bps) {
    }

    @Override
    public boolean matches(CraftingContainer inv, Level level) {
        return read(inv) != null;
    }

    @Override
    public ItemStack assemble(CraftingContainer inv, RegistryAccess access) {
        Input in = read(inv);
        if (in == null) {
            return ItemStack.EMPTY;
        }
        CompoundTag tag;
        ListTag parts;
        String title;
        boolean titled;
        if (in.score() == null) {
            tag = new CompoundTag();
            parts = new ListTag();
            title = "";
            titled = false;
        } else {
            tag = in.score().getTag().copy(); // 不改动合成格里的总谱
            parts = tag.getList(ScoreItem.KEY_PARTS, Tag.TAG_COMPOUND);
            for (int i = 0; i < parts.size(); i++) {
                parts.getCompound(i).remove(ScoreItem.PART_NOTES); // 音符数以后重新统计
            }
            ScoreItem.removeSignature(tag); // 署了名的加了声部就是改过了：变回没署名，记下改自哪首
            tag.remove(ScoreItem.KEY_ID);
            tag.remove(ScoreItem.KEY_VER);
            title = tag.getString(ScoreItem.KEY_TITLE);
            titled = !title.isEmpty(); // 旧标题非空就保留，否则取第一张已写乐谱的标题
        }
        for (CompoundTag sheet : in.sheets()) {
            CompoundTag p = new CompoundTag();
            if (sheet == null) {
                // 空白乐谱：空声部，没有 src，用 blank 标记
                p.putString(ScoreItem.PART_NAME, "");
                p.putInt(ScoreItem.PART_INS, MusicSheets.DEFAULT_PREV_INSTRUMENT);
                p.putByte(ScoreItem.PART_BLANK, (byte) 1);
            } else {
                p.putString(ScoreItem.PART_NAME, sheet.getString(MusicSheets.KEY_TITLE));
                p.putInt(ScoreItem.PART_INS, MusicSheets.prevInstrument(sheet));
                p.put(ScoreItem.PART_SRC, sheet.copy());
                if (!titled) {
                    title = sheet.getString(MusicSheets.KEY_TITLE); // 第一张已写乐谱的标题
                    titled = true;
                }
            }
            parts.add(p);
        }
        tag.putString(ScoreItem.KEY_TITLE, title);
        tag.putInt(ScoreItem.KEY_BPS, in.bps());
        tag.put(ScoreItem.KEY_PARTS, parts);
        ItemStack out = new ItemStack(ScoreRegistry.SCORE.get());
        out.setTag(tag);
        return out;
    }

    /**
     * 与默认一样全部消耗；加声部时（格子里有总谱）再删除旧总谱的存储文件——结果是新 id 的新总谱。
     * 只在服务端线程上删（单人游戏时客户端线程也能拿到服务器对象，所以要检查 isSameThread）。
     */
    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer inv) {
        NonNullList<ItemStack> out = super.getRemainingItems(inv);
        Item scoreItem = ScoreRegistry.SCORE.get();
        MinecraftServer server = Platform.currentServer();
        if (server == null || !server.isSameThread()) {
            return out;
        }
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(scoreItem) && stack.getTag() != null && stack.getTag().hasUUID(ScoreItem.KEY_ID)) {
                ScoreStorage.get(server).delete(stack.getTag().getUUID(ScoreItem.KEY_ID));
            }
        }
        return out;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ScoreRegistry.MERGE.get();
    }
}
