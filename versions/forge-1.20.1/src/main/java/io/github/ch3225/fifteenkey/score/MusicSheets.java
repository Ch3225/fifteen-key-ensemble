package io.github.ch3225.fifteenkey.score;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Music Maker 原版乐谱物品（xercamusic:music_sheet）的读取工具。不编译依赖 Music Maker：
 * 物品按注册名从注册表取，NBT 键名与默认值照抄 Music Maker 源码（ItemMusicSheet / GuiMusicSheet）。
 */
public final class MusicSheets {
    /** 原版乐谱的注册名。 */
    public static final ResourceLocation SHEET_ID = new ResourceLocation("xercamusic", "music_sheet");

    public static final String KEY_ID = "id";
    public static final String KEY_VERSION = "ver";
    public static final String KEY_TITLE = "title";
    /** 每秒格数，存为 byte。 */
    public static final String KEY_BPS = "bps";
    /** 预览乐器编号，存为 byte。 */
    public static final String KEY_PREV_INSTRUMENT = "prevIns";
    /** 编辑器高亮间隔，存为 byte。 */
    public static final String KEY_HIGHLIGHT = "hl";

    /** 没有 bps 时 Music Maker 编辑器与八音盒使用的默认值。 */
    public static final int DEFAULT_BPS = 8;
    /** 没有 prevIns 时的值（ItemMusicSheet.getPrevInstrument 返回 -1）。 */
    public static final int DEFAULT_PREV_INSTRUMENT = -1;
    /** 没有 hl 时编辑器使用的默认值。 */
    public static final int DEFAULT_HIGHLIGHT = 12;

    private static volatile Item sheetItem;

    private MusicSheets() {
    }

    /** 原版乐谱物品；Music Maker 没装（注册表里没有）时返回 null。 */
    public static Item sheetItem() {
        Item item = sheetItem;
        if (item == null) {
            Item found = BuiltInRegistries.ITEM.get(SHEET_ID);
            if (found == null || found == Items.AIR) {
                return null;
            }
            sheetItem = item = found;
        }
        return item;
    }

    /** 是不是原版乐谱（不管有没有内容）。 */
    public static boolean isSheet(ItemStack stack) {
        Item item = sheetItem();
        return item != null && !stack.isEmpty() && stack.is(item);
    }

    /** 已写内容的原版乐谱：带 UUID 的 id。 */
    public static boolean isWritten(ItemStack stack) {
        if (!isSheet(stack)) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && tag.hasUUID(KEY_ID);
    }

    /** 空白原版乐谱：与 Music Maker 的复制配方（RecipeNoteCloning）一样，以“没有 NBT”判断。 */
    public static boolean isBlank(ItemStack stack) {
        return isSheet(stack) && !stack.hasTag();
    }

    /** bps：与 Music Maker 编辑器相同，有键时按 byte 读，没有时为 8。 */
    public static int bps(CompoundTag tag) {
        return tag.contains(KEY_BPS) ? tag.getByte(KEY_BPS) : DEFAULT_BPS;
    }

    /** 预览乐器：有键时按 byte 读，没有时为 -1。 */
    public static int prevInstrument(CompoundTag tag) {
        return tag.contains(KEY_PREV_INSTRUMENT) ? tag.getByte(KEY_PREV_INSTRUMENT) : DEFAULT_PREV_INSTRUMENT;
    }

    /** 高亮间隔：有键时按 byte 读，没有时为 12。 */
    public static int highlight(CompoundTag tag) {
        return tag.contains(KEY_HIGHLIGHT) ? tag.getByte(KEY_HIGHLIGHT) : DEFAULT_HIGHLIGHT;
    }
}
