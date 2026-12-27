package io.github.ch3225.fifteenkey.score;

import com.mojang.logging.LogUtils;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Music Maker 原版乐谱物品（xercamusic:music_sheet）的读写。不编译依赖 Music Maker：物品和组件按注册名从注册表取。
 *
 * <p>1.21.1 的 Music Maker 把乐谱数据存在它自己的组件里（{@code xercamusic:sheet_*}，见它的 Items / ItemMusicSheet）。
 * 这里把它们换成 1.20.1 的 NBT 键名（{@link #tag}），总谱里的 {@code src} 就是这个形状，别的代码照旧按键读；
 * 拆分时 {@link #toStack} 再写回组件。不属于 Music Maker 的组件改动（如铁砧改名）放在 {@value #KEY_EXTRA} 里原样带回。</p>
 */
public final class MusicSheets {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** 原版乐谱的注册名。 */
    public static final ResourceLocation SHEET_ID = ResourceLocation.fromNamespaceAndPath("xercamusic", "music_sheet");

    public static final String KEY_ID = "id";
    public static final String KEY_VERSION = "ver";
    public static final String KEY_TITLE = "title";
    public static final String KEY_AUTHOR = "author";
    public static final String KEY_GENERATION = "generation";
    public static final String KEY_LENGTH = "l";
    public static final String KEY_VOLUME = "vol";
    public static final String KEY_PREV_INSTRUMENT_LOCKED = "piLocked";
    /** 每秒格数，存为 byte。 */
    public static final String KEY_BPS = "bps";
    /** 预览乐器编号，存为 byte。 */
    public static final String KEY_PREV_INSTRUMENT = "prevIns";
    /** 编辑器高亮间隔，存为 byte。 */
    public static final String KEY_HIGHLIGHT = "hl";
    /** 其它组件改动（DataComponentPatch 编码）。 */
    public static final String KEY_EXTRA = "components";

    /** 没有 bps 时 Music Maker 编辑器与八音盒使用的默认值。 */
    public static final int DEFAULT_BPS = 8;
    /** 没有 prevIns 时的值（ItemMusicSheet.getPrevInstrument 返回 -1）。 */
    public static final int DEFAULT_PREV_INSTRUMENT = -1;
    /** 没有 hl 时编辑器使用的默认值。 */
    public static final int DEFAULT_HIGHLIGHT = 12;

    /** 署名乐谱的堆叠上限（ItemMusicSheet.SIGNED_STACK_SIZE）。 */
    private static final int SIGNED_STACK_SIZE = 16;

    private static volatile Item sheetItem;

    private MusicSheets() {
    }

    /** 原版乐谱物品；Music Maker 没装（注册表里没有）时返回 null。 */
    public static Item sheetItem() {
        Item item = sheetItem;
        if (item == null) {
            Item found = BuiltInRegistries.ITEM.get(SHEET_ID);
            if (found == Items.AIR) {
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

    /** 已写内容的原版乐谱：带 id 组件。 */
    public static boolean isWritten(ItemStack stack) {
        return isSheet(stack) && read(stack, "sheet_id") != null;
    }

    /** 空白原版乐谱：没有任何组件改动（对应 1.20.1 的“没有 NBT”）。 */
    public static boolean isBlank(ItemStack stack) {
        return isSheet(stack) && stack.getComponentsPatch().isEmpty();
    }

    /** 乐谱数据（1.20.1 的键名）；没有任何组件改动时 null。返回的是新对象。 */
    public static @Nullable CompoundTag tag(ItemStack stack) {
        if (stack.getComponentsPatch().isEmpty()) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        UUID id = read(stack, "sheet_id");
        if (id != null) {
            tag.putUUID(KEY_ID, id);
        }
        putInt(tag, KEY_VERSION, read(stack, "sheet_version"));
        putInt(tag, KEY_LENGTH, read(stack, "sheet_length"));
        putInt(tag, KEY_GENERATION, read(stack, "sheet_generation"));
        putByte(tag, KEY_BPS, read(stack, "sheet_bps"));
        putByte(tag, KEY_PREV_INSTRUMENT, read(stack, "sheet_prev_instrument"));
        putByte(tag, KEY_HIGHLIGHT, read(stack, "sheet_highlight_interval"));
        Boolean locked = read(stack, "sheet_prev_instrument_locked");
        if (locked != null) {
            tag.putBoolean(KEY_PREV_INSTRUMENT_LOCKED, locked);
        }
        Float volume = read(stack, "sheet_volume");
        if (volume != null) {
            tag.putFloat(KEY_VOLUME, volume);
        }
        String title = read(stack, "sheet_title");
        if (title != null) {
            tag.putString(KEY_TITLE, title);
        }
        String author = read(stack, "sheet_author");
        if (author != null) {
            tag.putString(KEY_AUTHOR, author);
        }
        putExtra(tag, stack);
        return tag;
    }

    /** 按 {@link #tag} 的数据造一张原版乐谱；Music Maker 没装时为空物品。 */
    public static ItemStack toStack(CompoundTag tag) {
        Item item = sheetItem();
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack out = new ItemStack(item);
        if (tag.contains(KEY_EXTRA)) {
            DataComponentPatch.CODEC.parse(NbtOps.INSTANCE, tag.get(KEY_EXTRA))
                    .resultOrPartial(e -> LOGGER.warn("Cannot restore sheet components: {}", e))
                    .ifPresent(out::applyComponents);
        }
        if (tag.hasUUID(KEY_ID)) {
            write(out, "sheet_id", tag.getUUID(KEY_ID));
        }
        if (tag.contains(KEY_VERSION, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_version", tag.getInt(KEY_VERSION));
        }
        if (tag.contains(KEY_LENGTH, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_length", tag.getInt(KEY_LENGTH));
        }
        if (tag.contains(KEY_GENERATION, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_generation", tag.getInt(KEY_GENERATION));
        }
        if (tag.contains(KEY_BPS, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_bps", tag.getByte(KEY_BPS));
        }
        if (tag.contains(KEY_PREV_INSTRUMENT, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_prev_instrument", tag.getByte(KEY_PREV_INSTRUMENT));
        }
        if (tag.contains(KEY_HIGHLIGHT, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_highlight_interval", tag.getByte(KEY_HIGHLIGHT));
        }
        if (tag.contains(KEY_PREV_INSTRUMENT_LOCKED, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_prev_instrument_locked", tag.getBoolean(KEY_PREV_INSTRUMENT_LOCKED));
        }
        if (tag.contains(KEY_VOLUME, Tag.TAG_ANY_NUMERIC)) {
            write(out, "sheet_volume", tag.getFloat(KEY_VOLUME));
        }
        if (tag.contains(KEY_TITLE, Tag.TAG_STRING)) {
            write(out, "sheet_title", tag.getString(KEY_TITLE));
        }
        if (tag.contains(KEY_AUTHOR, Tag.TAG_STRING)) {
            write(out, "sheet_author", tag.getString(KEY_AUTHOR));
        }
        if (tag.getInt(KEY_GENERATION) > 0) {
            out.set(DataComponents.MAX_STACK_SIZE, SIGNED_STACK_SIZE);
        }
        return out;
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

    // ======================= 内部 =======================

    @SuppressWarnings("unchecked")
    private static <T> @Nullable DataComponentType<T> type(String path) {
        return (DataComponentType<T>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(
                ResourceLocation.fromNamespaceAndPath("xercamusic", path));
    }

    private static <T> @Nullable T read(ItemStack stack, String path) {
        DataComponentType<T> t = type(path);
        return t == null ? null : stack.get(t);
    }

    private static <T> void write(ItemStack stack, String path, T value) {
        DataComponentType<T> t = type(path);
        if (t != null) {
            stack.set(t, value);
        }
    }

    private static void putInt(CompoundTag tag, String key, @Nullable Number value) {
        if (value != null) {
            tag.putInt(key, value.intValue());
        }
    }

    private static void putByte(CompoundTag tag, String key, @Nullable Number value) {
        if (value != null) {
            tag.putByte(key, value.byteValue());
        }
    }

    /** Music Maker 组件和堆叠上限之外的组件改动。 */
    private static void putExtra(CompoundTag tag, ItemStack stack) {
        DataComponentPatch.Builder builder = DataComponentPatch.builder();
        for (Map.Entry<DataComponentType<?>, Optional<?>> e : stack.getComponentsPatch().entrySet()) {
            DataComponentType<?> t = e.getKey();
            ResourceLocation id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(t);
            if (t == DataComponents.MAX_STACK_SIZE || t.isTransient()
                    || id != null && id.getNamespace().equals("xercamusic")) {
                continue;
            }
            copy(builder, t, e.getValue());
        }
        DataComponentPatch extra = builder.build();
        if (!extra.isEmpty()) {
            DataComponentPatch.CODEC.encodeStart(NbtOps.INSTANCE, extra)
                    .resultOrPartial(err -> LOGGER.warn("Cannot keep sheet components: {}", err))
                    .ifPresent(nbt -> tag.put(KEY_EXTRA, nbt));
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void copy(DataComponentPatch.Builder builder, DataComponentType<T> type, Optional<?> value) {
        if (value.isPresent()) {
            builder.set(type, (T) value.get());
        } else {
            builder.remove(type);
        }
    }
}
