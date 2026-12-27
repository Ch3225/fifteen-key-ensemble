package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.library.Owner;
import io.github.ch3225.fifteenkey.core.library.Library;
import net.minecraft.core.registries.BuiltInRegistries;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.ConversionResult;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import io.github.ch3225.fifteenkey.editor.ScoreEditorOpener;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 总谱物品 fifteen_key_ensemble:score。
 *
 * <p>物品数据（详见 docs/score-design.md；1.21.1 里这个 compound 存在 minecraft:custom_data 组件，见 {@link ItemNbt}）：
 * <pre>
 * id:    UUID   内容存到服务端之后才有（{@link ScoreStorage}）
 * ver:   int    内容版本
 * title: string 第一张原版乐谱的标题（可为空）
 * bps:   int    原版乐谱共同的 bps（拆回原版时用）
 * parts: list   按声部顺序：name: string, ins: int,
 *               notes: int（音符数；-1 = 原数据缺失；没有 = 还没统计）,
 *               src: compound（原版乐谱物品的完整 NBT 原样拷贝；空白乐谱的声部没有 src）,
 *               blank: byte 1（仅空白乐谱的声部：name 为空、ins = -1、notes 存储时记 0）
 * sig:   compound 署了名才有：by = 署名人的角色名, owner = 署名人的 UUID 字符串。这时 id = 曲库里的曲子编号、
 *               ver = 那首的版本号；物品只是引用，内容在曲库里（决策 #46～#48），那首更新后物品跟着变
 * base:  compound 从署了名的谱子改出来的草稿才有：piece = 那首的编号（UUID）, owner / by = 那首主人的 UUID 字符串 / 名字
 * </pre>
 * 没有 NBT（或 parts 为空）的是空白总谱。合成出来时只有 title/bps/parts，
 * 第一次在服务端被合成取出或放在背包里时才把内容存到服务端（{@link #ensureStored}）。</p>
 */
public class ScoreItem extends Item {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String KEY_ID = "id";
    public static final String KEY_VER = "ver";
    public static final String KEY_TITLE = "title";
    public static final String KEY_BPS = "bps";
    public static final String KEY_PARTS = "parts";
    public static final String PART_NAME = "name";
    public static final String PART_INS = "ins";
    public static final String PART_NOTES = "notes";
    public static final String PART_SRC = "src";
    /** 空白乐谱声部的标记（byte 1）：这个声部没有 src、没有音符。 */
    public static final String PART_BLANK = "blank";

    /**
     * 预置乐谱物品的标记（string，预置 id 如 {@code fifteen_key_ensemble:twinkle}）。创造栏里的预置物品只带这一个键，
     * 第一次在服务端进背包 / 被打开时由 {@link #instantiatePreset} 换成一份独立的、存好的总谱（并去掉此键）。
     */
    public static final String KEY_PRESET = "preset";

    /** 署名（compound：{@link #SIGN_BY}、{@link #SIGN_OWNER}）。 */
    public static final String KEY_SIG = "sig";
    /** 草稿改自哪首署了名的曲子（compound：{@link #BASE_PIECE}、{@link #SIGN_OWNER}、{@link #SIGN_BY}）。 */
    public static final String KEY_BASE = "base";
    public static final String SIGN_BY = "by";
    public static final String SIGN_OWNER = "owner";
    public static final String BASE_PIECE = "piece";

    /** 原数据缺失的声部的音符数。 */
    public static final int NOTES_MISSING = -1;

    /** 转换或保存失败过的 parts（按哈希记）：不每 tick 重试、不刷日志。 */
    private static final Set<Integer> FAILED = new HashSet<>();
    private static final int MAX_FAILED = 1024;

    public ScoreItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    /** 声部列表（没有时为空列表；返回的是 tag 里的实际对象；tag 是物品数据的副本时改完要写回）。 */
    public static ListTag parts(@Nullable CompoundTag tag) {
        return tag == null ? new ListTag() : tag.getList(KEY_PARTS, Tag.TAG_COMPOUND);
    }

    // ======================= 署名（决策 #46～#48） =======================

    /** 是不是署了名的总谱（曲库里一首曲子的引用）。 */
    public static boolean isSigned(@Nullable CompoundTag tag) {
        return tag != null && tag.contains(KEY_SIG, Tag.TAG_COMPOUND) && tag.hasUUID(KEY_ID);
    }

    /** 署名人的角色名；没署名时为空串。 */
    public static String signer(@Nullable CompoundTag tag) {
        return isSigned(tag) ? tag.getCompound(KEY_SIG).getString(SIGN_BY) : "";
    }

    /** 这张总谱对应曲库里的哪首：署了名的是它自己，草稿是它改自的那首；都不是时为 null。 */
    public static @Nullable UUID libraryPiece(@Nullable CompoundTag tag) {
        if (tag == null) {
            return null;
        }
        if (isSigned(tag)) {
            return tag.getUUID(KEY_ID);
        }
        CompoundTag base = tag.getCompound(KEY_BASE);
        return base.hasUUID(BASE_PIECE) ? base.getUUID(BASE_PIECE) : null;
    }

    /** 在物品数据上记下署名，去掉 base。id / ver 等由调用方写。 */
    public static void putSignature(CompoundTag tag, Owner owner) {
        CompoundTag sig = new CompoundTag();
        sig.putString(SIGN_BY, owner.name());
        sig.putString(SIGN_OWNER, owner.id().toString());
        tag.put(KEY_SIG, sig);
        tag.remove(KEY_BASE);
    }

    /**
     * 署了名的变回没署名：去掉 sig，把原来那首记进 base。要在换掉 id 之前调用；没署名的什么都不改（已有的 base 留着）。
     */
    public static void removeSignature(CompoundTag tag) {
        if (isSigned(tag)) {
            CompoundTag sig = tag.getCompound(KEY_SIG);
            CompoundTag base = new CompoundTag();
            base.putUUID(BASE_PIECE, tag.getUUID(KEY_ID));
            base.putString(SIGN_OWNER, sig.getString(SIGN_OWNER));
            base.putString(SIGN_BY, sig.getString(SIGN_BY));
            tag.put(KEY_BASE, base);
        }
        tag.remove(KEY_SIG);
    }

    /** 按一份谱子重写物品上的摘要：id、ver、title、parts（只有 name / ins / notes，没有 src）；bps 没有时才补。 */
    private static void writeSummary(CompoundTag tag, UUID id, int version, Score score) {
        ListTag parts = new ListTag();
        for (Part p : score.parts()) {
            CompoundTag pt = new CompoundTag();
            pt.putString(PART_NAME, p.name());
            pt.putInt(PART_INS, p.defaultInstrument());
            pt.putInt(PART_NOTES, ScoreTimeline.soundingNotes(p, score.tempo()).size());
            parts.add(pt);
        }
        tag.putUUID(KEY_ID, id);
        tag.putInt(KEY_VER, version);
        tag.putString(KEY_TITLE, score.meta().title());
        if (!tag.contains(KEY_BPS, Tag.TAG_ANY_NUMERIC)) {
            tag.putInt(KEY_BPS, NEW_PRESET_BPS);
        }
        tag.put(KEY_PARTS, parts);
    }

    /** 把这张总谱变成曲库里一首的引用（取出时用；调用方先查过 {@link #isUnwritten}）。 */
    public static void writeReference(ItemStack stack, UUID piece, int rev, Score score, Owner owner) {
        CompoundTag tag = ItemNbt.get(stack);
        if (tag == null) {
            tag = new CompoundTag();
        }
        writeSummary(tag, piece, rev, score);
        putSignature(tag, owner);
        ItemNbt.set(stack, tag);
    }

    /**
     * 这张总谱是不是“还没写东西”（可以从曲库取一首放上来）：没有 NBT、没有声部、各声部都是空白乐谱，
     * 或存着的草稿里一个音都没有。署了名的、预置曲、草稿读不出来的都不算。
     */
    public static boolean isUnwritten(ItemStack stack, MinecraftServer server) {
        CompoundTag tag = ItemNbt.get(stack);
        if (tag == null) {
            return true;
        }
        if (isPresetStack(tag) || isSigned(tag)) {
            return false;
        }
        ListTag parts = parts(tag);
        boolean blank = true;
        for (int i = 0; i < parts.size(); i++) {
            blank &= isBlankPart(parts.getCompound(i));
        }
        if (blank) {
            return true;
        }
        Score stored = tag.hasUUID(KEY_ID) ? ScoreStorage.get(server).load(tag.getUUID(KEY_ID)) : null;
        return stored != null && !Library.hasNotes(stored);
    }

    /**
     * 署了名的总谱跟着曲库变：那首的版本号和物品上的不一样时，按现在的内容重写摘要。
     * 每个背包 tick 都会来，所以先只比内存里的版本号；曲库里已经没有这首、或这一版读不出来时不动。
     */
    private static void followLibrary(ItemStack stack, MinecraftServer server) {
        CompoundTag seen = ItemNbt.peek(stack); // 只读
        if (!isSigned(seen)) {
            return;
        }
        UUID id = seen.getUUID(KEY_ID);
        ScoreStorage storage = ScoreStorage.get(server);
        int rev = storage.library().rev(id);
        if (rev == 0 || rev == seen.getInt(KEY_VER) || storage.failedBefore(id, rev)) {
            return;
        }
        Score score = storage.load(id);
        if (score == null) {
            return;
        }
        CompoundTag tag = ItemNbt.get(stack);
        writeSummary(tag, id, storage.library().rev(id), score); // 读的时候曲库可能退回了旧版本，再问一次
        ItemNbt.set(stack, tag);
    }

    /** 署了名的有附魔光泽（和 Music Maker 的署名乐谱一样）。 */
    @Override
    public boolean isFoil(ItemStack stack) {
        return ItemNbt.contains(stack, KEY_SIG) || super.isFoil(stack);
    }

    @Override
    public Component getName(ItemStack stack) {
        CompoundTag tag = ItemNbt.get(stack);
        if (tag != null && isPresetStack(tag)) {
            PresetScores.Summary s = PresetScoreManager.summaryOf(tag.getString(KEY_PRESET));
            return s == null ? Component.translatable("fifteen_key_ensemble.score.preset.unknown_name") : Component.literal(s.title());
        }
        if (tag != null) {
            String title = tag.getString(KEY_TITLE);
            if (!title.isEmpty()) {
                return Component.literal(title);
            }
        }
        return super.getName(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag tag = ItemNbt.get(stack);
        if (tag != null && isPresetStack(tag)) {
            appendPresetHover(tag.getString(KEY_PRESET), tooltip);
            return;
        }
        ListTag parts = parts(tag);
        if (tag == null || parts.isEmpty()) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.hint_make").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.hint_edit").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (isSigned(tag)) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.signed", signer(tag), tag.getInt(KEY_VER))
                    .withStyle(ChatFormatting.AQUA));
        } else if (tag.contains(KEY_BASE, Tag.TAG_COMPOUND)) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.unsigned_changes").withStyle(ChatFormatting.YELLOW));
        }
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.summary", parts.size(), tag.getInt(KEY_BPS)));
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag p = parts.getCompound(i);
            String name = p.getString(PART_NAME);
            Component nameC = name.isEmpty() ? Component.translatable("fifteen_key_ensemble.score.untitled") : Component.literal(name);
            Component line;
            if (!p.contains(PART_NOTES, Tag.TAG_ANY_NUMERIC)) {
                line = Component.translatable("fifteen_key_ensemble.score.part_unknown", i + 1, nameC);
            } else if (p.getInt(PART_NOTES) < 0) {
                line = Component.translatable("fifteen_key_ensemble.score.part_missing", i + 1, nameC);
            } else {
                line = Component.translatable("fifteen_key_ensemble.score.part", i + 1, nameC, p.getInt(PART_NOTES));
            }
            tooltip.add(line);
        }
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.hint_split").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.hint_add").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.hint_edit").withStyle(ChatFormatting.GRAY));
    }

    /**
     * 右键（不潜行）：在服务端准备乐谱并发给客户端打开编辑器（{@link ScoreEditorOpener}）。
     * 潜行时不处理，留给别的交互。
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            ScoreEditorOpener.open(serverPlayer, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void onCraftedBy(ItemStack stack, Level level, Player player) {
        if (!level.isClientSide && level.getServer() != null) {
            ensureStored(stack, level.getServer());
        }
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide) {
            return;
        }
        // 便宜的检查放前面：存过的（有 id）或空白的直接返回（contains 不复制数据）；署了名的只比一次版本号
        if (ItemNbt.contains(stack, KEY_ID)) {
            if (ItemNbt.contains(stack, KEY_SIG) && level.getServer() != null) {
                followLibrary(stack, level.getServer());
            }
            return;
        }
        CompoundTag tag = ItemNbt.get(stack);
        if (tag == null) {
            return;
        }
        boolean preset = isPresetStack(tag);
        if (!preset && (!tag.contains(KEY_PARTS, Tag.TAG_LIST) || MusicMakerBridge.isBroken())) {
            return;
        }
        MinecraftServer server = level.getServer();
        if (server != null) {
            ensureStored(stack, server);
            if (preset && entity instanceof ServerPlayer owner) { // 自带的曲谱第一次进玩家的背包
                io.github.ch3225.fifteenkey.advance.Achievements.award(owner, io.github.ch3225.fifteenkey.advance.Achievements.CLASSIC_SCORE);
            }
        }
    }

    /**
     * 还没存到服务端的总谱（有声部、没有 id）：按各声部 src 里的原版乐谱从 Music Maker 取音符，
     * 转换成 {@link Score} 存起来，再在物品上写 id、ver = 1 和各声部的音符数。只在服务端线程调用。
     *
     * <p>某张原版乐谱的数据找不到时，该声部为空声部、音符数记 -1（记一条警告），总谱照样存。
     * Music Maker 接口对不上时什么都不改（物品保持没有 id），之后也不再尝试。</p>
     *
     * <p>署了名的总谱：曲库里那首更新过的话，物品上的摘要跟着变（{@link #followLibrary}）。</p>
     */
    public static void ensureStored(ItemStack stack, MinecraftServer server) {
        CompoundTag tag = ItemNbt.get(stack); // 副本：改完要写回
        if (tag != null && isPresetStack(tag)) {
            instantiatePreset(stack, server);
            return;
        }
        if (isSigned(tag)) {
            followLibrary(stack, server);
            return;
        }
        if (tag == null || tag.hasUUID(KEY_ID) || MusicMakerBridge.isBroken()) {
            return;
        }
        ListTag parts = parts(tag);
        if (parts.isEmpty()) {
            return;
        }
        int key = parts.hashCode();
        if (FAILED.contains(key)) {
            return;
        }
        int bps = tag.getInt(KEY_BPS);
        List<LegacyConverter.LegacySheet> sheets = new ArrayList<>(parts.size());
        int[] counts = new int[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag p = parts.getCompound(i);
            CompoundTag src = p.getCompound(PART_SRC);
            List<SheetNote> notes = null;
            if (isBlankPart(p)) {
                notes = List.of(); // 空白乐谱的声部：空声部，不查 Music Maker，也不警告
            } else if (src.hasUUID(MusicSheets.KEY_ID)) {
                UUID sheetId = src.getUUID(MusicSheets.KEY_ID);
                try {
                    notes = MusicMakerBridge.loadNotes(sheetId, src.getInt(MusicSheets.KEY_VERSION), server);
                } catch (MusicMakerBridge.BrokenException e) {
                    return; // 已记过日志
                } catch (RuntimeException e) {
                    LOGGER.warn("Reading sheet {} for score part {} failed", sheetId, i + 1, e);
                }
                if (notes == null) {
                    LOGGER.warn("Sheet data {} (ver {}) not found on the server; score part {} will be empty",
                            sheetId, src.getInt(MusicSheets.KEY_VERSION), i + 1);
                }
            } else {
                LOGGER.warn("Score part {} has no source sheet id; it will be empty", i + 1);
            }
            counts[i] = notes == null ? NOTES_MISSING : notes.size();
            SheetData data = new SheetData(notes == null ? List.of() : notes, bps, MusicSheets.highlight(src));
            sheets.add(new LegacyConverter.LegacySheet(data, p.getInt(PART_INS), p.getString(PART_NAME)));
        }
        Score score;
        try {
            ConversionResult result = LegacyConverter.convert(sheets);
            score = result.score();
            if (LOGGER.isDebugEnabled()) {
                for (String w : result.warnings()) {
                    LOGGER.debug("Score conversion: {}", w);
                }
            }
        } catch (RuntimeException e) {
            markFailed(key);
            LOGGER.error("Cannot convert sheets into a score", e);
            return;
        }
        UUID id = UUID.randomUUID();
        if (!ScoreStorage.get(server).save(id, score)) {
            markFailed(key);
            return;
        }
        tag.putUUID(KEY_ID, id);
        tag.putInt(KEY_VER, score.meta().version());
        for (int i = 0; i < parts.size(); i++) {
            parts.getCompound(i).putInt(PART_NOTES, counts[i]);
        }
        ItemNbt.set(stack, tag);
    }

    /** 是不是还没实例化的预置物品（有 preset 键、没有 id、没有声部）。 */
    public static boolean isPresetStack(CompoundTag tag) {
        return tag.contains(KEY_PRESET, Tag.TAG_STRING) && !tag.hasUUID(KEY_ID) && !tag.contains(KEY_PARTS, Tag.TAG_LIST);
    }

    /**
     * 把预置物品换成一份独立的总谱：新 uuid，乐谱内容存到服务端存储，物品改写成存好的总谱的形状
     * （id / ver / title / bps / parts[name, ins, notes]），去掉 preset 键。每一份各自独立，之后可以随便编辑。
     * 预置不存在（数据包删了、id 写错）时什么都不做，物品保持原样，不会崩。只在服务端线程调用。
     *
     * @return 是否实例化了
     */
    public static boolean instantiatePreset(ItemStack stack, MinecraftServer server) {
        CompoundTag tag = ItemNbt.get(stack); // 副本：改完要写回
        if (tag == null || !isPresetStack(tag)) {
            return false;
        }
        PresetScoreManager.Entry entry = PresetScoreManager.get(tag.getString(KEY_PRESET));
        if (entry == null) {
            return false;
        }
        Score preset = entry.score();
        Score score = new Score(new ScoreMeta(preset.meta().title(), preset.meta().author(), 1),
                preset.tempo(), preset.timeSigs(), preset.keySigs(), preset.parts());
        UUID id = UUID.randomUUID();
        if (!ScoreStorage.get(server).save(id, score)) {
            return false;
        }
        tag.remove(KEY_PRESET);
        tag.remove(KEY_BPS);
        writeSummary(tag, id, score.meta().version(), score);
        ItemNbt.set(stack, tag);
        return true;
    }

    /** 预置总谱物品上记的 bps（拆回原版乐谱时用；同编辑器新建的总谱）。 */
    private static final int NEW_PRESET_BPS = 8;

    /** 预置物品的提示：预置标记、各声部和乐器、使用说明；预置不存在时提示未知。 */
    private static void appendPresetHover(String id, List<Component> tooltip) {
        PresetScores.Summary s = PresetScoreManager.summaryOf(id);
        if (s == null) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.unknown", id).withStyle(ChatFormatting.RED));
            return;
        }
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.tag").withStyle(ChatFormatting.AQUA));
        if (!s.author().isEmpty()) {
            tooltip.add(Component.literal(s.author()).withStyle(ChatFormatting.GRAY));
        }
        if (!s.credit().work().isEmpty()) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.work", s.credit().work()).withStyle(ChatFormatting.DARK_GRAY));
        }
        if (!s.credit().reference().isEmpty()) {
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.reference", s.credit().reference()).withStyle(ChatFormatting.DARK_GRAY));
        }
        for (int i = 0; i < s.parts().size(); i++) {
            PresetScores.PartSummary p = s.parts().get(i);
            Component name = p.name().isEmpty() ? Component.translatable("fifteen_key_ensemble.score.untitled") : Component.literal(p.name());
            Component ins = Component.literal("?");
            if (!p.instrument().isEmpty()) {
                ResourceLocation rl = ResourceLocation.tryParse(p.instrument());
                Item item = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
                ins = item == null || item == Items.AIR ? Component.literal(p.instrument()) : item.getDescription();
            }
            tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.part", i + 1, name, ins));
        }
        tooltip.add(Component.translatable("fifteen_key_ensemble.score.preset.hint").withStyle(ChatFormatting.GRAY));
    }

    /** 声部是不是空白乐谱的声部（带 blank 标记）。 */
    public static boolean isBlankPart(CompoundTag part) {
        return part.getByte(PART_BLANK) != 0;
    }

    private static void markFailed(int key) {
        if (FAILED.size() >= MAX_FAILED) {
            FAILED.clear();
        }
        FAILED.add(key);
    }

    /**
     * 拆分时更新服务端存储（只在服务端线程调用）。{@code remaining} 是拆分后留在合成格里的总谱
     * （已去掉最后一个声部；null 表示总谱用完了），{@code original} 是拆分前的总谱。
     * <ul>
     *   <li>原总谱没有 id：存储里没有它，什么都不做。</li>
     *   <li>用完了：删除存储文件（署了名的在曲库里，不动）。</li>
     *   <li>存储里的总谱不存在或声部数与物品不符：去掉 remaining 上的 id/ver，之后按 src 重新存。</li>
     *   <li>否则去掉存储里的最后一个声部，以同一 id、ver + 1 保存，并把新 ver 写到 remaining 上。
     *       原件是署了名的时不动曲库：剩下的那张变成新草稿（新 id、ver = 1，记下 base）。</li>
     * </ul>
     */
    static void splitStored(ItemStack original, @Nullable ItemStack remaining, MinecraftServer server) {
        CompoundTag orig = ItemNbt.get(original);
        if (orig == null || !orig.hasUUID(KEY_ID)) {
            return;
        }
        UUID id = orig.getUUID(KEY_ID);
        ScoreStorage storage = ScoreStorage.get(server);
        if (remaining == null) {
            storage.delete(id);
            return;
        }
        CompoundTag rem = ItemNbt.get(remaining); // 副本：改完要写回
        if (rem == null) {
            rem = new CompoundTag();
        }
        boolean signed = isSigned(orig);
        if (signed) {
            removeSignature(rem); // 趁 rem 上还是那首的编号
        }
        Score stored = storage.load(id);
        int itemParts = parts(orig).size();
        if (stored == null || stored.parts().size() != itemParts) {
            rem.remove(KEY_ID);
            rem.remove(KEY_VER);
            ItemNbt.set(remaining, rem);
            return;
        }
        List<Part> kept = new ArrayList<>(stored.parts().subList(0, itemParts - 1));
        ScoreMeta meta = stored.meta();
        int ver = signed ? 1 : meta.version() + 1;
        UUID saveId = signed ? UUID.randomUUID() : id;
        Score updated = new Score(new ScoreMeta(meta.title(), meta.author(), ver),
                stored.tempo(), stored.timeSigs(), stored.keySigs(), kept);
        if (storage.save(saveId, updated)) {
            rem.putUUID(KEY_ID, saveId);
            rem.putInt(KEY_VER, ver);
        } else {
            rem.remove(KEY_ID);
            rem.remove(KEY_VER);
        }
        ItemNbt.set(remaining, rem);
    }
}
