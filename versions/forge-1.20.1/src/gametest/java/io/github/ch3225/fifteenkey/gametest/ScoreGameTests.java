package io.github.ch3225.fifteenkey.gametest;

import com.mojang.authlib.GameProfile;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.editor.EditorHost;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import xerca.xercamusic.common.item.IItemInstrument;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.editor.ScoreEditorOpener;
import io.github.ch3225.fifteenkey.editor.ScorePayload;
import io.github.ch3225.fifteenkey.editor.ScoreSaveHandler;
import io.github.ch3225.fifteenkey.core.play.PlaybackPlan;
import io.github.ch3225.fifteenkey.play.LegacySheetScores;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

/**
 * 总谱（合成 / 延迟存储 / 拆分）的服务端自动测试。在专用服务器环境（runGameTestServer）里与 Music Maker 一起运行，
 * 测试代码直接调用 Music Maker 的 MusicManager 写入原版乐谱数据。
 *
 * <p>每个测试只用自己新建的乐谱（随机 UUID），互不影响；结构模板 fifteen_key_ensemble:empty 是一个 1×1×1 的空气方块。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class ScoreGameTests {
    private static final String TEMPLATE = "empty";
    private static final ResourceLocation MERGE_ID = new ResourceLocation("fifteen_key_ensemble", "score_merge");
    private static final ResourceLocation SPLIT_ID = new ResourceLocation("fifteen_key_ensemble", "score_split");
    private static final ResourceLocation SCORE_ITEM = new ResourceLocation("fifteen_key_ensemble", "score");
    private static final ResourceLocation SHEET_ITEM = new ResourceLocation("xercamusic", "music_sheet");

    /** 第一张乐谱：旋律 + 末尾一个等长等音量的和弦（满足精确往返条件：单一 bps 8、无重叠）。 */
    private static final List<SheetNote> NOTES_A = List.of(
            new SheetNote(60, 0, 4, 64),
            new SheetNote(62, 4, 4, 64),
            new SheetNote(64, 8, 8, 80),
            new SheetNote(60, 16, 4, 100),
            new SheetNote(64, 16, 4, 100));
    /** 第二张乐谱：低音。 */
    private static final List<SheetNote> NOTES_B = List.of(
            new SheetNote(48, 0, 8, 70),
            new SheetNote(55, 8, 8, 70));

    // ======================= 工具 =======================

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new GameTestAssertException(message);
        }
    }

    private static void checkEq(Object expected, Object actual, String what) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new GameTestAssertException(what + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static Item item(ResourceLocation id) {
        Item item = ForgeRegistries.ITEMS.getValue(id);
        check(item != null && item != Items.AIR, "item " + id + " is not registered");
        return item;
    }

    private static CraftingRecipe recipe(MinecraftServer server, ResourceLocation id) {
        Optional<? extends Recipe<?>> r = server.getRecipeManager().byKey(id);
        check(r.isPresent(), "recipe " + id + " is not loaded");
        check(r.get() instanceof CraftingRecipe, "recipe " + id + " is not a crafting recipe: " + r.get());
        return (CraftingRecipe) r.get();
    }

    /** 把音符写进 Music Maker 的服务端数据（与客户端编辑器保存时相同的入口）。 */
    private static UUID seed(MinecraftServer server, List<SheetNote> notes) {
        UUID id = UUID.randomUUID();
        List<NoteEvent> events = new ArrayList<>();
        for (SheetNote n : notes) {
            events.add(new NoteEvent((byte) n.pitch(), (short) n.time(), (byte) n.volume(), (byte) n.length()));
        }
        MusicManager.setMusicData(id, 1, events, server);
        return id;
    }

    /** 已写原版乐谱的物品 NBT（与 Music Maker 编辑器写出的键和类型一致）。 */
    private static CompoundTag sheetTag(UUID id, String title, int bps, int prevIns) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putInt("ver", 1);
        t.putByte("bps", (byte) bps);
        t.putString("title", title);
        t.putByte("prevIns", (byte) prevIns);
        t.putInt("generation", 1);
        t.putString("author", "Tester");
        return t;
    }

    private static ItemStack sheet(CompoundTag tag) {
        ItemStack s = new ItemStack(item(SHEET_ITEM));
        s.setTag(tag.copy());
        return s;
    }

    private static ItemStack blankSheet() {
        return new ItemStack(item(SHEET_ITEM));
    }

    /** 不属于任何界面的 3×3 合成格（TransientCraftingContainer 改动时会通知 menu，所以给一个空 menu）。 */
    private static CraftingContainer grid(ItemStack... stacks) {
        AbstractContainerMenu dummy = new AbstractContainerMenu(null, -1) {
            @Override
            public ItemStack quickMoveStack(Player player, int index) {
                return ItemStack.EMPTY;
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }
        };
        CraftingContainer inv = new TransientCraftingContainer(dummy, 3, 3);
        for (int i = 0; i < stacks.length; i++) {
            inv.setItem(i, stacks[i]);
        }
        return inv;
    }

    private static List<ItemStack> snapshot(CraftingContainer inv) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            out.add(inv.getItem(i).copy());
        }
        return out;
    }

    private static void checkUnchanged(List<ItemStack> before, CraftingContainer inv, String when) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            check(ItemStack.matches(before.get(i), inv.getItem(i)),
                    when + ": grid slot " + i + " changed from " + before.get(i) + before.get(i).getTag()
                            + " to " + inv.getItem(i) + inv.getItem(i).getTag());
        }
    }

    private static void checkNeither(MinecraftServer server, ServerLevel level, CraftingContainer inv, String what) {
        check(!recipe(server, MERGE_ID).matches(inv, level), what + ": merge recipe must not match");
        check(!recipe(server, SPLIT_ID).matches(inv, level), what + ": split recipe must not match");
    }

    private static Path scoreFile(MinecraftServer server, UUID id) {
        return server.getWorldPath(LevelResource.ROOT).resolve("fifteen_key_ensemble").resolve("scores").resolve(id + ".nbt");
    }

    /** 两张已写数据的乐谱（A、B）及其合成结果。 */
    private record Merged(CompoundTag tagA, CompoundTag tagB, ItemStack score) {
    }

    private static Merged mergeTwo(MinecraftServer server, ServerLevel level) {
        CompoundTag a = sheetTag(seed(server, NOTES_A), "Melody", 8, 3);
        CompoundTag b = sheetTag(seed(server, NOTES_B), "Bass", 8, 5);
        CraftingContainer inv = grid(sheet(a), new ItemStack(Items.BOOK), sheet(b));
        CraftingRecipe merge = recipe(server, MERGE_ID);
        check(merge.matches(inv, level), "merge recipe should match book + 2 sheets");
        ItemStack out = merge.assemble(inv, level.registryAccess());
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(out.getItem()), "merge result item");
        return new Merged(a, b, out);
    }

    // ======================= 测试 =======================

    /** T1：物品、序列化器已注册，两个配方从数据包加载进了 RecipeManager。 */
    @GameTest(template = TEMPLATE)
    public static void registration(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        item(SCORE_ITEM);
        item(SHEET_ITEM);
        check(ForgeRegistries.RECIPE_SERIALIZERS.containsKey(MERGE_ID), "serializer fifteen_key_ensemble:score_merge missing");
        check(ForgeRegistries.RECIPE_SERIALIZERS.containsKey(SPLIT_ID), "serializer fifteen_key_ensemble:score_split missing");
        checkEq(MERGE_ID, ForgeRegistries.RECIPE_SERIALIZERS.getKey(recipe(server, MERGE_ID).getSerializer()), "merge serializer");
        checkEq(SPLIT_ID, ForgeRegistries.RECIPE_SERIALIZERS.getKey(recipe(server, SPLIT_ID).getSerializer()), "split serializer");
        check(server.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                .anyMatch(r -> r.getId().equals(MERGE_ID)), "merge recipe not among crafting recipes");
        helper.succeed();
    }

    /** T2：书 + 两张乐谱 → 总谱：title、bps、按格子顺序的 parts（src = 乐谱 NBT），还没有 id；输入不变。 */
    @GameTest(template = TEMPLATE)
    public static void merge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CompoundTag a = sheetTag(seed(server, NOTES_A), "Melody", 8, 3);
        CompoundTag b = sheetTag(seed(server, NOTES_B), "Bass", 8, 5);
        CraftingContainer inv = grid(sheet(a), new ItemStack(Items.BOOK), sheet(b));
        List<ItemStack> before = snapshot(inv);

        Optional<CraftingRecipe> found = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, inv, level);
        check(found.isPresent(), "no crafting recipe matches book + 2 sheets");
        checkEq(MERGE_ID, found.get().getId(), "matched recipe");
        check(!recipe(server, SPLIT_ID).matches(inv, level), "split recipe must not match book + 2 sheets");

        ItemStack out = found.get().assemble(inv, level.registryAccess());
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(out.getItem()), "result item");
        CompoundTag tag = out.getTag();
        check(tag != null, "result has no NBT");
        checkEq("Melody", tag.getString("title"), "title");
        checkEq(8, tag.getInt("bps"), "bps");
        check(!tag.contains("id"), "freshly assembled score must not have an id yet");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(2, parts.size(), "part count");
        checkEq(a, parts.getCompound(0).getCompound("src"), "part 1 src");
        checkEq(b, parts.getCompound(1).getCompound("src"), "part 2 src");
        checkEq("Melody", parts.getCompound(0).getString("name"), "part 1 name");
        checkEq(3, parts.getCompound(0).getInt("ins"), "part 1 ins");
        checkEq(5, parts.getCompound(1).getInt("ins"), "part 2 ins");
        check(!parts.getCompound(0).contains("notes"), "part notes must not be counted before storing");
        checkUnchanged(before, inv, "after assemble");
        helper.succeed();
    }

    /** T3：不该匹配的组合两个配方都不匹配；8 张、1 张乐谱 + 书可以合成。 */
    @GameTest(template = TEMPLATE)
    public static void mergeNegative(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CompoundTag a = sheetTag(seed(server, NOTES_A), "A", 8, 0);
        CompoundTag b = sheetTag(seed(server, NOTES_B), "B", 8, 0);
        CompoundTag fast = sheetTag(seed(server, NOTES_B), "Fast", 10, 0);
        ItemStack book = new ItemStack(Items.BOOK);

        checkNeither(server, level, grid(book.copy(), sheet(a), sheet(fast)), "different bps");
        checkNeither(server, level, grid(sheet(a), sheet(b)), "sheets without book");
        CompoundTag noId = sheetTag(UUID.randomUUID(), "NoId", 8, 0);
        noId.remove("id"); // 有 NBT 但没有 id：既不是已写也不是空白
        checkNeither(server, level, grid(book.copy(), sheet(noId)), "sheet with NBT but no id");
        checkNeither(server, level, grid(book.copy(), sheet(a), sheet(noId)), "sheet with NBT but no id among written");
        checkNeither(server, level, grid(book.copy(), blankSheet(), sheet(noId)), "sheet with NBT but no id among blank");
        // 空白乐谱现在可以参与合成（即使别的已写乐谱 bps 不同，也只看已写的）
        CraftingRecipe mergeRecipe = recipe(server, MERGE_ID);
        check(mergeRecipe.matches(grid(book.copy(), sheet(a), blankSheet(), sheet(b)), level), "blank sheet among written should match");
        checkNeither(server, level, grid(book.copy(), sheet(a), blankSheet(), sheet(fast)), "different bps with a blank sheet in between");
        check(!recipe(server, SPLIT_ID).matches(grid(book.copy(), sheet(a), blankSheet(), sheet(b)), level),
                "split recipe must not match book + sheets");
        checkNeither(server, level, grid(book.copy(), sheet(a), new ItemStack(Items.STICK)), "unrelated item");
        checkNeither(server, level, grid(book.copy()), "book alone");
        checkNeither(server, level, grid(book.copy(), book.copy(), sheet(a)), "two books");

        CraftingRecipe merge = recipe(server, MERGE_ID);
        ItemStack[] eight = new ItemStack[9];
        eight[0] = book.copy();
        for (int i = 1; i < 9; i++) {
            eight[i] = sheet(i % 2 == 0 ? a : b);
        }
        CraftingContainer full = grid(eight);
        check(merge.matches(full, level), "book + 8 sheets should match");
        checkEq(8, merge.assemble(full, level.registryAccess()).getTag().getList("parts", Tag.TAG_COMPOUND).size(),
                "parts for 8 sheets");
        CraftingContainer single = grid(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, sheet(a), ItemStack.EMPTY, book.copy());
        check(merge.matches(single, level), "book + 1 sheet should match");
        checkEq(1, merge.assemble(single, level.registryAccess()).getTag().getList("parts", Tag.TAG_COMPOUND).size(),
                "parts for 1 sheet");
        helper.succeed();
    }

    /** T4：延迟存储：写 id/ver/notes，存档里有文件，读回的总谱能精确换回原版音符；再调用一次不变。 */
    @GameTest(template = TEMPLATE)
    public static void lazyStore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ItemStack score = mergeTwo(server, level).score();

        ScoreItem.ensureStored(score, server);
        CompoundTag tag = score.getTag();
        check(tag.hasUUID("id"), "score has no id after ensureStored");
        UUID id = tag.getUUID("id");
        checkEq(1, tag.getInt("ver"), "ver");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(NOTES_A.size(), parts.getCompound(0).getInt("notes"), "part 1 note count");
        checkEq(NOTES_B.size(), parts.getCompound(1).getInt("notes"), "part 2 note count");
        check(Files.isRegularFile(scoreFile(server, id)), "score file missing: " + scoreFile(server, id));

        ScoreStorage.clear(); // 丢掉缓存，确认是从文件读回来的
        Score stored = ScoreStorage.get(server).load(id);
        check(stored != null, "stored score cannot be loaded");
        checkEq(2, stored.parts().size(), "stored part count");
        checkEq(NOTES_A, LegacyConverter.toLegacy(stored, 0, 8).sheet().notes(), "part 1 round trip");
        checkEq(NOTES_B, LegacyConverter.toLegacy(stored, 1, 8).sheet().notes(), "part 2 round trip");

        CompoundTag before = tag.copy();
        ScoreItem.ensureStored(score, server);
        checkEq(before, score.getTag(), "second ensureStored changed the item");
        helper.succeed();
    }

    /** T5：拆分：取回最后一个声部的原乐谱，总谱留在格子里少一个声部（同 id、ver + 1）；最后一次拆完删除存储。 */
    @GameTest(template = TEMPLATE)
    public static void split(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Merged m = mergeTwo(server, level);
        ItemStack score = m.score();
        ScoreItem.ensureStored(score, server);
        UUID id = score.getTag().getUUID("id");
        CraftingRecipe split = recipe(server, SPLIT_ID);

        // 第一次拆分
        CraftingContainer inv = grid(ItemStack.EMPTY, score.copy(), ItemStack.EMPTY, blankSheet());
        List<ItemStack> before = snapshot(inv);
        Optional<CraftingRecipe> found = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, inv, level);
        check(found.isPresent(), "no crafting recipe matches score + blank sheet");
        checkEq(SPLIT_ID, found.get().getId(), "matched recipe");
        check(!recipe(server, MERGE_ID).matches(inv, level), "merge recipe must not match score + blank sheet");
        ItemStack out = split.assemble(inv, level.registryAccess());
        checkEq(SHEET_ITEM, ForgeRegistries.ITEMS.getKey(out.getItem()), "split result item");
        checkEq(m.tagB(), out.getTag(), "split result tag (second sheet)");
        checkUnchanged(before, inv, "after assemble");
        NonNullList<ItemStack> rest = split.getRemainingItems(inv);
        checkUnchanged(before, inv, "after getRemainingItems");
        for (int i = 0; i < rest.size(); i++) {
            if (i != 1) {
                check(rest.get(i).isEmpty(), "unexpected remaining item in slot " + i + ": " + rest.get(i));
            }
        }
        ItemStack remaining = rest.get(1);
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(remaining.getItem()), "remaining item");
        CompoundTag rt = remaining.getTag();
        checkEq(1, rt.getList("parts", Tag.TAG_COMPOUND).size(), "remaining part count");
        checkEq(m.tagA(), rt.getList("parts", Tag.TAG_COMPOUND).getCompound(0).getCompound("src"), "remaining part src");
        check(rt.hasUUID("id"), "remaining score lost its id");
        checkEq(id, rt.getUUID("id"), "remaining id");
        checkEq(2, rt.getInt("ver"), "remaining ver");
        Score stored = ScoreStorage.get(server).load(id);
        check(stored != null, "stored score missing after first split");
        checkEq(1, stored.parts().size(), "stored part count after first split");
        checkEq(2, stored.meta().version(), "stored version after first split");

        // 第二次拆分：总谱用完
        CraftingContainer inv2 = grid(blankSheet(), remaining.copy());
        check(split.matches(inv2, level), "split should match the remaining score");
        ItemStack out2 = split.assemble(inv2, level.registryAccess());
        checkEq(m.tagA(), out2.getTag(), "second split result tag (first sheet)");
        NonNullList<ItemStack> rest2 = split.getRemainingItems(inv2);
        for (int i = 0; i < rest2.size(); i++) {
            check(rest2.get(i).isEmpty(), "nothing should remain after the last split, slot " + i + ": " + rest2.get(i));
        }
        check(!Files.exists(scoreFile(server, id)), "score file should be deleted after the last split");
        check(ScoreStorage.get(server).load(id) == null, "storage still returns the used-up score");

        // 最后一个声部没有 src：不匹配
        CompoundTag broken = remaining.getTag().copy();
        ListTag bp = broken.getList("parts", Tag.TAG_COMPOUND);
        CompoundTag noSrc = new CompoundTag();
        noSrc.putString("name", "NoSource");
        bp.add(noSrc);
        ItemStack brokenScore = new ItemStack(item(SCORE_ITEM));
        brokenScore.setTag(broken);
        check(!split.matches(grid(brokenScore, blankSheet()), level), "score whose last part has no src must not match");
        // 空白总谱也不匹配
        check(!split.matches(grid(new ItemStack(item(SCORE_ITEM)), blankSheet()), level), "blank score must not match");
        helper.succeed();
    }

    /** T8（a）：书 + 两张空白乐谱 → bps 8、两个 blank 声部（没有 src）、标题为空；输入不变。 */
    @GameTest(template = TEMPLATE)
    public static void mergeBlankOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CraftingContainer inv = grid(blankSheet(), new ItemStack(Items.BOOK), blankSheet());
        List<ItemStack> before = snapshot(inv);
        Optional<CraftingRecipe> found = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, inv, level);
        check(found.isPresent(), "no crafting recipe matches book + 2 blank sheets");
        checkEq(MERGE_ID, found.get().getId(), "matched recipe");
        ItemStack out = found.get().assemble(inv, level.registryAccess());
        CompoundTag tag = out.getTag();
        check(tag != null, "result has no NBT");
        checkEq("", tag.getString("title"), "title");
        checkEq(8, tag.getInt("bps"), "bps");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(2, parts.size(), "part count");
        for (int i = 0; i < 2; i++) {
            CompoundTag p = parts.getCompound(i);
            checkEq((byte) 1, p.getByte(ScoreItem.PART_BLANK), "part " + (i + 1) + " blank marker");
            check(p.contains(ScoreItem.PART_BLANK, Tag.TAG_BYTE), "blank marker must be a byte");
            check(!p.contains("src"), "blank part " + (i + 1) + " must not have src");
            checkEq("", p.getString("name"), "blank part name");
            checkEq(-1, p.getInt("ins"), "blank part ins");
        }
        checkUnchanged(before, inv, "after assemble");
        helper.succeed();
    }

    /** T8（b、c）：书 + 已写 + 空白（按格子顺序）→ 总谱；存储；两次拆分（先得到无 NBT 的空白乐谱，再得到原乐谱）。 */
    @GameTest(template = TEMPLATE)
    public static void mergeWrittenAndBlank(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CompoundTag a = sheetTag(seed(server, NOTES_A), "Melody", 12, 3); // 12：证明 bps 取自已写乐谱而不是默认 8
        CraftingContainer inv = grid(new ItemStack(Items.BOOK), sheet(a), blankSheet());
        List<ItemStack> before = snapshot(inv);
        CraftingRecipe merge = recipe(server, MERGE_ID);
        check(merge.matches(inv, level), "book + written + blank should match");
        ItemStack score = merge.assemble(inv, level.registryAccess());
        checkUnchanged(before, inv, "after assemble");
        CompoundTag tag = score.getTag();
        checkEq(12, tag.getInt("bps"), "bps from the written sheet");
        checkEq("Melody", tag.getString("title"), "title of the first written sheet");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(2, parts.size(), "part count");
        checkEq(a, parts.getCompound(0).getCompound("src"), "part 1 src");
        check(!parts.getCompound(0).contains(ScoreItem.PART_BLANK), "part 1 must not be blank");
        check(!parts.getCompound(1).contains("src"), "part 2 must not have src");
        checkEq((byte) 1, parts.getCompound(1).getByte(ScoreItem.PART_BLANK), "part 2 blank marker");

        // 标题取第一张“已写”乐谱：空白在前、已写在后
        ItemStack score2 = merge.assemble(grid(blankSheet(), new ItemStack(Items.BOOK), sheet(a)), level.registryAccess());
        checkEq("Melody", score2.getTag().getString("title"), "title when the blank sheet comes first");
        checkEq((byte) 1, score2.getTag().getList("parts", Tag.TAG_COMPOUND).getCompound(0).getByte(ScoreItem.PART_BLANK),
                "first part blank when the blank sheet comes first");

        // 存储：不需要“缺失数据”警告；blank 声部 notes = 0
        ScoreItem.ensureStored(score, server);
        check(score.getTag().hasUUID("id"), "score has no id after ensureStored");
        UUID id = score.getTag().getUUID("id");
        ListTag stored = score.getTag().getList("parts", Tag.TAG_COMPOUND);
        checkEq(NOTES_A.size(), stored.getCompound(0).getInt("notes"), "part 1 note count");
        checkEq(0, stored.getCompound(1).getInt("notes"), "blank part note count");
        Score loaded = ScoreStorage.get(server).load(id);
        check(loaded != null && loaded.parts().size() == 2, "stored score should have 2 parts");
        checkEq(NOTES_A, LegacyConverter.toLegacy(loaded, 0, 12).sheet().notes(), "part 1 round trip");

        // 拆分 1：最后一个声部是空白的 → 没有任何 NBT 的空白乐谱
        CraftingRecipe split = recipe(server, SPLIT_ID);
        CraftingContainer sInv = grid(score.copy(), blankSheet());
        check(split.matches(sInv, level), "split should match score with a blank last part");
        ItemStack back = split.assemble(sInv, level.registryAccess());
        checkEq(SHEET_ITEM, ForgeRegistries.ITEMS.getKey(back.getItem()), "split result item");
        check(!back.hasTag(), "split of a blank part must give a sheet without any NBT, was " + back.getTag());
        List<ItemStack> sBefore = snapshot(sInv);
        NonNullList<ItemStack> rest = split.getRemainingItems(sInv);
        checkUnchanged(sBefore, sInv, "after getRemainingItems");
        ItemStack remaining = rest.get(0);
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(remaining.getItem()), "remaining item");
        checkEq(1, remaining.getTag().getList("parts", Tag.TAG_COMPOUND).size(), "remaining part count");
        checkEq(id, remaining.getTag().getUUID("id"), "remaining id");
        checkEq(2, remaining.getTag().getInt("ver"), "remaining ver");
        Score after = ScoreStorage.get(server).load(id);
        check(after != null && after.parts().size() == 1, "stored score should have 1 part after the first split");

        // 拆分 2：得到已写乐谱的原 NBT
        CraftingContainer sInv2 = grid(blankSheet(), remaining.copy());
        check(split.matches(sInv2, level), "split should match the remaining score");
        checkEq(a, split.assemble(sInv2, level.registryAccess()).getTag(), "second split result tag");
        helper.succeed();
    }

    /**
     * T9（d，部分）：创造栏的内容无法在专用服务器环境里断言（BuildCreativeModeTabContentsEvent 会加载客户端事件类，
     * 重建栏内容时直接抛 "invalid dist DEDICATED_SERVER"），所以只检查我们按注册名匹配的栏确实存在。
     */
    @GameTest(template = TEMPLATE)
    public static void musicTabRegistered(GameTestHelper helper) {
        check(BuiltInRegistries.CREATIVE_MODE_TAB.containsKey(ScoreRegistry.MUSIC_MAKER_TAB),
                "Music Maker creative tab " + ScoreRegistry.MUSIC_MAKER_TAB + " is not registered");
        helper.succeed();
    }

    /** T10：加声部：书 + 已存总谱 + 乐谱 → 三个声部的新总谱（无 id/ver/notes）；旧文件删除；再存得到新 id。 */
    @GameTest(template = TEMPLATE)
    public static void appendBasic(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Merged m = mergeTwo(server, level);
        ItemStack old = m.score();
        ScoreItem.ensureStored(old, server);
        UUID oldId = old.getTag().getUUID("id");
        check(Files.isRegularFile(scoreFile(server, oldId)), "old score file missing");
        CompoundTag c = sheetTag(seed(server, NOTES_B), "Third", 8, 7);
        // 总谱在格子里的位置无关紧要：放在中间
        CraftingContainer inv = grid(sheet(c), old.copy(), new ItemStack(Items.BOOK));
        List<ItemStack> before = snapshot(inv);

        Optional<CraftingRecipe> found = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, inv, level);
        check(found.isPresent(), "no crafting recipe matches book + score + sheet");
        checkEq(MERGE_ID, found.get().getId(), "matched recipe");
        check(!recipe(server, SPLIT_ID).matches(inv, level), "split recipe must not match book + score + sheet");
        ItemStack out = found.get().assemble(inv, level.registryAccess());
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(out.getItem()), "result item");
        CompoundTag tag = out.getTag();
        check(!tag.contains("id"), "appended score must not keep the id");
        check(!tag.contains("ver"), "appended score must not keep ver");
        checkEq("Melody", tag.getString("title"), "title");
        checkEq(8, tag.getInt("bps"), "bps");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(3, parts.size(), "part count");
        checkEq(m.tagA(), parts.getCompound(0).getCompound("src"), "part 1 src");
        checkEq(m.tagB(), parts.getCompound(1).getCompound("src"), "part 2 src");
        checkEq(c, parts.getCompound(2).getCompound("src"), "part 3 src");
        checkEq("Third", parts.getCompound(2).getString("name"), "part 3 name");
        checkEq(7, parts.getCompound(2).getInt("ins"), "part 3 ins");
        for (int i = 0; i < 3; i++) {
            check(!parts.getCompound(i).contains("notes"), "part " + (i + 1) + " must not keep notes");
        }
        checkUnchanged(before, inv, "after assemble");

        NonNullList<ItemStack> rest = found.get().getRemainingItems(inv);
        for (int i = 0; i < rest.size(); i++) {
            check(rest.get(i).isEmpty(), "everything must be consumed, slot " + i + ": " + rest.get(i));
        }
        checkUnchanged(before, inv, "after getRemainingItems");
        check(!Files.exists(scoreFile(server, oldId)), "old score file should be deleted");

        ScoreItem.ensureStored(out, server);
        CompoundTag t2 = out.getTag();
        check(t2.hasUUID("id"), "appended score was not stored");
        check(!oldId.equals(t2.getUUID("id")), "appended score must get a new id");
        checkEq(1, t2.getInt("ver"), "ver");
        ListTag p2 = t2.getList("parts", Tag.TAG_COMPOUND);
        checkEq(NOTES_A.size(), p2.getCompound(0).getInt("notes"), "part 1 note count");
        checkEq(NOTES_B.size(), p2.getCompound(1).getInt("notes"), "part 2 note count");
        checkEq(NOTES_B.size(), p2.getCompound(2).getInt("notes"), "part 3 note count");
        Score stored = ScoreStorage.get(server).load(t2.getUUID("id"));
        check(stored != null && stored.parts().size() == 3, "stored score should have 3 parts");
        helper.succeed();
    }

    /** T11：加声部的反例：两个配方都不匹配。 */
    @GameTest(template = TEMPLATE)
    public static void appendNegative(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ItemStack score = mergeTwo(server, level).score();
        ItemStack score2 = mergeTwo(server, level).score();
        CompoundTag fast = sheetTag(seed(server, NOTES_B), "Fast", 12, 0);
        CompoundTag ok = sheetTag(seed(server, NOTES_B), "Ok", 8, 0);
        ItemStack book = new ItemStack(Items.BOOK);

        checkNeither(server, level, grid(book.copy(), score.copy(), sheet(fast)), "different bps than a score with written parts");
        checkNeither(server, level, grid(book.copy(), score.copy(), score2.copy(), sheet(ok)), "two scores");
        checkNeither(server, level, grid(book.copy(), score.copy()), "book + score only");
        checkNeither(server, level, grid(book.copy(), new ItemStack(item(SCORE_ITEM)), sheet(ok)), "blank score item");
        CompoundTag broken = score.getTag().copy();
        CompoundTag neither = new CompoundTag();
        neither.putString("name", "Edited");
        broken.getList("parts", Tag.TAG_COMPOUND).add(neither);
        ItemStack brokenScore = new ItemStack(item(SCORE_ITEM));
        brokenScore.setTag(broken);
        checkNeither(server, level, grid(book.copy(), brokenScore, sheet(ok)), "part with neither src nor blank");
        // 参照：同样的格子里换成正常的总谱是匹配的
        check(recipe(server, MERGE_ID).matches(grid(book.copy(), score.copy(), sheet(ok)), level), "reference grid should match");
        helper.succeed();
    }

    /** T12：往全是空白声部的总谱加声部：bps 取新已写乐谱的，标题取它的标题；没有已写时 bps 不变。 */
    @GameTest(template = TEMPLATE)
    public static void appendToBlankScore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CraftingRecipe merge = recipe(server, MERGE_ID);
        ItemStack book = new ItemStack(Items.BOOK);
        ItemStack blankScore = merge.assemble(grid(blankSheet(), book.copy(), blankSheet()), level.registryAccess());
        checkEq(8, blankScore.getTag().getInt("bps"), "all-blank score bps");

        CompoundTag w = sheetTag(seed(server, NOTES_A), "Wide", 12, 2);
        CraftingContainer inv = grid(book.copy(), blankScore.copy(), sheet(w));
        List<ItemStack> before = snapshot(inv);
        check(merge.matches(inv, level), "book + all-blank score + written sheet (bps 12) should match");
        check(!recipe(server, SPLIT_ID).matches(inv, level), "split must not match");
        CompoundTag tag = merge.assemble(inv, level.registryAccess()).getTag();
        checkEq(12, tag.getInt("bps"), "bps from the new written sheet");
        checkEq("Wide", tag.getString("title"), "title from the new written sheet");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(3, parts.size(), "part count");
        checkEq((byte) 1, parts.getCompound(0).getByte(ScoreItem.PART_BLANK), "part 1 blank");
        checkEq((byte) 1, parts.getCompound(1).getByte(ScoreItem.PART_BLANK), "part 2 blank");
        checkEq(w, parts.getCompound(2).getCompound("src"), "part 3 src");
        checkUnchanged(before, inv, "after assemble");

        // 新乐谱之间 bps 不同：不匹配
        CompoundTag w2 = sheetTag(seed(server, NOTES_B), "Other", 10, 2);
        checkNeither(server, level, grid(book.copy(), blankScore.copy(), sheet(w), sheet(w2)), "new sheets with different bps");
        // 只加空白乐谱：bps 保持
        CompoundTag t2 = merge.assemble(grid(book.copy(), blankScore.copy(), blankSheet()), level.registryAccess()).getTag();
        checkEq(8, t2.getInt("bps"), "bps unchanged when only blank sheets are added");
        checkEq(3, t2.getList("parts", Tag.TAG_COMPOUND).size(), "part count with a blank sheet added");
        helper.succeed();
    }

    /** T13：加声部之后再拆分：先拿回刚加进去的那张乐谱；没有书时总谱 + 空白乐谱仍是拆分。 */
    @GameTest(template = TEMPLATE)
    public static void appendThenSplit(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Merged m = mergeTwo(server, level);
        ItemStack old = m.score();
        ScoreItem.ensureStored(old, server);
        CompoundTag c = sheetTag(seed(server, NOTES_A), "Third", 8, 7);
        CraftingRecipe merge = recipe(server, MERGE_ID);
        ItemStack out = merge.assemble(grid(new ItemStack(Items.BOOK), old.copy(), sheet(c)), level.registryAccess());
        ScoreItem.ensureStored(out, server);
        UUID newId = out.getTag().getUUID("id");

        CraftingContainer inv = grid(out.copy(), blankSheet());
        check(!merge.matches(inv, level), "merge must not match score + blank sheet (no book)");
        CraftingRecipe split = recipe(server, SPLIT_ID);
        check(split.matches(inv, level), "split should match the appended score + blank sheet");
        checkEq(c, split.assemble(inv, level.registryAccess()).getTag(), "first split result (the appended sheet)");
        NonNullList<ItemStack> rest = split.getRemainingItems(inv);
        ItemStack remaining = rest.get(0);
        checkEq(2, remaining.getTag().getList("parts", Tag.TAG_COMPOUND).size(), "remaining part count");
        checkEq(newId, remaining.getTag().getUUID("id"), "remaining id");
        checkEq(2, remaining.getTag().getInt("ver"), "remaining ver");
        Score stored = ScoreStorage.get(server).load(newId);
        check(stored != null && stored.parts().size() == 2, "stored score should have 2 parts after the split");
        helper.succeed();
    }

    /** T6：Music Maker 里找不到的乐谱：该声部 notes = -1，另一个声部正常，总谱照样存。 */
    @GameTest(template = TEMPLATE)
    public static void missingData(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CompoundTag a = sheetTag(seed(server, NOTES_A), "Known", 8, 0);
        CompoundTag ghost = sheetTag(UUID.randomUUID(), "Ghost", 8, 0); // 没有写入 Music Maker
        CraftingContainer inv = grid(new ItemStack(Items.BOOK), sheet(a), sheet(ghost));
        ItemStack score = recipe(server, MERGE_ID).assemble(inv, level.registryAccess());
        ScoreItem.ensureStored(score, server);
        CompoundTag tag = score.getTag();
        check(tag.hasUUID("id"), "score with a missing part was not stored");
        ListTag parts = tag.getList("parts", Tag.TAG_COMPOUND);
        checkEq(NOTES_A.size(), parts.getCompound(0).getInt("notes"), "known part note count");
        checkEq(-1, parts.getCompound(1).getInt("notes"), "missing part note count");
        check(Files.isRegularFile(scoreFile(server, tag.getUUID("id"))), "score file missing");
        Score stored = ScoreStorage.get(server).load(tag.getUUID("id"));
        check(stored != null && stored.parts().size() == 2, "stored score should have 2 parts");
        helper.succeed();
    }

    /**
     * T7：端到端：FakePlayer 打开原版工作台界面，像玩家一样往格子里放东西、点结果格取出。
     * 合成：取出的总谱已有 id（onCraftedBy），书和乐谱被消耗。拆分：取出第二张乐谱，格子里留下一个声部的总谱。
     */
    @GameTest(template = TEMPLATE)
    public static void craftingMenu(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CompoundTag a = sheetTag(seed(server, NOTES_A), "Melody", 8, 3);
        CompoundTag b = sheetTag(seed(server, NOTES_B), "Bass", 8, 5);
        FakePlayer player = FakePlayerFactory.getMinecraft(level);
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        CraftingMenu menu = new CraftingMenu(1, player.getInventory(), ContainerLevelAccess.create(level, pos));
        // 槽位：0 = 结果，1..9 = 合成格，10.. = 背包
        menu.getSlot(1).set(sheet(a));
        menu.getSlot(2).set(new ItemStack(Items.BOOK));
        menu.getSlot(3).set(sheet(b));
        ItemStack preview = menu.getSlot(0).getItem();
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(preview.getItem()), "result slot after filling the grid");
        check(!preview.getTag().contains("id"), "result preview must not be stored yet");

        menu.clicked(0, 0, ClickType.PICKUP, player);
        ItemStack taken = menu.getCarried();
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(taken.getItem()), "taken item");
        check(taken.getTag().hasUUID("id"), "taken score has no id (onCraftedBy did not store it)");
        UUID id = taken.getTag().getUUID("id");
        check(Files.isRegularFile(scoreFile(server, id)), "score file missing after crafting");
        for (int i = 1; i <= 9; i++) {
            check(menu.getSlot(i).getItem().isEmpty(), "grid slot " + i + " not consumed: " + menu.getSlot(i).getItem());
        }
        check(menu.getSlot(0).getItem().isEmpty(), "result slot should be empty after crafting");

        // 拆分
        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(5).set(taken);
        menu.getSlot(9).set(blankSheet());
        checkEq(SHEET_ITEM, ForgeRegistries.ITEMS.getKey(menu.getSlot(0).getItem().getItem()), "split preview item");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        ItemStack sheetBack = menu.getCarried();
        checkEq(SHEET_ITEM, ForgeRegistries.ITEMS.getKey(sheetBack.getItem()), "split taken item");
        checkEq(b, sheetBack.getTag(), "split taken sheet tag");
        check(menu.getSlot(9).getItem().isEmpty(), "blank sheet not consumed");
        ItemStack left = menu.getSlot(5).getItem();
        checkEq(SCORE_ITEM, ForgeRegistries.ITEMS.getKey(left.getItem()), "score left in the grid");
        checkEq(1, left.getTag().getList("parts", Tag.TAG_COMPOUND).size(), "parts left");
        checkEq(id, left.getTag().getUUID("id"), "id of the score left");
        checkEq(2, left.getTag().getInt("ver"), "ver of the score left");
        Score stored = ScoreStorage.get(server).load(id);
        check(stored != null && stored.parts().size() == 1, "stored score should have 1 part after the split");
        menu.setCarried(ItemStack.EMPTY);
        for (int i = 1; i <= 9; i++) {
            menu.getSlot(i).set(ItemStack.EMPTY);
        }
        helper.succeed();
    }

    // ======================= 编辑器：打开 / 保存 / 传输 =======================

    /** 每个测试一个自己的 FakePlayer（互不影响手里的物品）。 */
    private static FakePlayer editorPlayer(ServerLevel level) {
        return FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "fke_editor"));
    }

    /** 已存储的两声部总谱（A 旋律、B 低音），放在玩家主手里。 */
    private record Held(Merged merged, ItemStack stack, UUID id, Score stored) {
    }

    private static Held holdStored(ServerLevel level, FakePlayer player) {
        MinecraftServer server = level.getServer();
        Merged m = mergeTwo(server, level);
        ItemStack stack = m.score();
        ScoreItem.ensureStored(stack, server);
        UUID id = stack.getTag().getUUID("id");
        Score stored = ScoreStorage.get(server).load(id);
        check(stored != null && stored.parts().size() == 2, "stored 2-part score expected");
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return new Held(m, stack, id, stored);
    }

    private static Score withParts(Score s, String title, List<Part> parts) {
        return new Score(new ScoreMeta(title, s.meta().author(), s.meta().version()), s.tempo(), s.timeSigs(), s.keySigs(), parts);
    }

    private static ListTag itemParts(ItemStack stack) {
        return stack.getTag().getList("parts", Tag.TAG_COMPOUND);
    }

    private static int sounding(Part p, Score s) {
        return ScoreTimeline.soundingNotes(p, s.tempo()).size();
    }

    /** 读回存储（先清缓存，确认文件内容）。 */
    private static Score reload(MinecraftServer server, UUID id) {
        ScoreStorage.clear();
        Score s = ScoreStorage.get(server).load(id);
        check(s != null, "score " + id + " cannot be loaded from file");
        return s;
    }

    /** E1：保存正例：版本 +1，文件内容 = 发来的乐谱（版本换成新的），物品 NBT 更新，两个声部都保留 src。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveHappyPath(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        Score sent = withParts(h.stored(), "New Title", h.stored().parts());

        ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, sent);
        check(r.ok(), "save should succeed, got " + r);
        checkEq(2, r.version(), "result version");
        checkEq(h.id(), r.id(), "result id");
        checkEq(ScoreSaveHandler.MSG_SAVED, r.messageKey(), "result message");
        Score file = reload(server, h.id());
        checkEq(new Score(new ScoreMeta("New Title", sent.meta().author(), 2), sent.tempo(), sent.timeSigs(),
                sent.keySigs(), sent.parts()), file, "stored score");

        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        CompoundTag tag = held.getTag();
        checkEq(h.id(), tag.getUUID("id"), "item id");
        checkEq(2, tag.getInt("ver"), "item ver");
        checkEq("New Title", tag.getString("title"), "item title");
        checkEq(8, tag.getInt("bps"), "item bps kept");
        ListTag parts = itemParts(held);
        checkEq(2, parts.size(), "item part count");
        for (int i = 0; i < 2; i++) {
            Part p = sent.parts().get(i);
            CompoundTag pt = parts.getCompound(i);
            checkEq(p.name(), pt.getString("name"), "part " + (i + 1) + " name");
            checkEq(p.defaultInstrument(), pt.getInt("ins"), "part " + (i + 1) + " ins");
            checkEq(sounding(p, sent), pt.getInt("notes"), "part " + (i + 1) + " notes");
        }
        checkEq(NOTES_A.size(), parts.getCompound(0).getInt("notes"), "part 1 notes = sheet A note count");
        checkEq(h.merged().tagA(), parts.getCompound(0).getCompound("src"), "part 1 src kept");
        checkEq(h.merged().tagB(), parts.getCompound(1).getCompound("src"), "part 2 src kept");
        helper.succeed();
    }

    /** E2：调换声部顺序：src 跟着内容走。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveReorder(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        List<Part> ps = h.stored().parts();
        Score sent = withParts(h.stored(), "", List.of(ps.get(1), ps.get(0)));
        ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, sent);
        check(r.ok(), "save should succeed, got " + r);
        ListTag parts = itemParts(player.getItemInHand(InteractionHand.MAIN_HAND));
        checkEq(h.merged().tagB(), parts.getCompound(0).getCompound("src"), "new part 1 (old part 2) src");
        checkEq(h.merged().tagA(), parts.getCompound(1).getCompound("src"), "new part 2 (old part 1) src");
        checkEq(ps.get(1).name(), parts.getCompound(0).getString("name"), "new part 1 name");
        helper.succeed();
    }

    /** E3：改了音符的声部失去 src；没改的保留。改名、换乐器不算改内容。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveEditedAndRenamed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        Part a = h.stored().parts().get(0);
        Part b = h.stored().parts().get(1);
        // A：去掉第一个非空旋律线的第一个事件
        List<Voice> vs = new ArrayList<>(a.voices());
        int vi = 0;
        while (vs.get(vi).events().isEmpty()) vi++;
        Voice v = vs.get(vi);
        vs.set(vi, new Voice(v.staff(), v.events().subList(1, v.events().size())));
        Part editedA = new Part(a.name(), a.defaultInstrument(), a.staffType(), vs, a.dynamics(), a.hairpins());
        // B：改名 + 换乐器
        Part renamedB = new Part("Renamed", 9, b.staffType(), b.voices(), b.dynamics(), b.hairpins());
        Score sent = withParts(h.stored(), "T", List.of(editedA, renamedB));
        checkEq(List.of(), sent.validate(), "edited score must be valid");

        ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, sent);
        check(r.ok(), "save should succeed, got " + r);
        ListTag parts = itemParts(player.getItemInHand(InteractionHand.MAIN_HAND));
        CompoundTag p1 = parts.getCompound(0);
        check(!p1.contains("src"), "edited part must lose src");
        check(!p1.contains("blank"), "edited part must not be blank");
        checkEq(sounding(editedA, sent), p1.getInt("notes"), "edited part notes");
        CompoundTag p2 = parts.getCompound(1);
        checkEq(h.merged().tagB(), p2.getCompound("src"), "renamed part keeps src");
        checkEq("Renamed", p2.getString("name"), "renamed part name");
        checkEq(9, p2.getInt("ins"), "renamed part ins");
        helper.succeed();
    }

    /** E4：新加的空声部既没有 src 也没有 blank。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveAddedPart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        List<Part> ps = new ArrayList<>(h.stored().parts());
        ps.add(EditorDefaults.emptyPart("New"));
        Score sent = withParts(h.stored(), "", ps);
        ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, sent);
        check(r.ok(), "save should succeed, got " + r);
        ListTag parts = itemParts(player.getItemInHand(InteractionHand.MAIN_HAND));
        checkEq(3, parts.size(), "part count");
        CompoundTag p3 = parts.getCompound(2);
        check(!p3.contains("src"), "added part must not have src");
        check(!p3.contains("blank"), "added part must not be blank");
        checkEq("New", p3.getString("name"), "added part name");
        checkEq(0, p3.getInt("notes"), "added part notes");
        checkEq(h.merged().tagA(), parts.getCompound(0).getCompound("src"), "part 1 src kept");
        checkEq(h.merged().tagB(), parts.getCompound(1).getCompound("src"), "part 2 src kept");
        helper.succeed();
    }

    /** E5：空白总谱：打开时是合法的默认乐谱（不存盘）；保存后得到新 id、ver 1、bps 8。 */
    @GameTest(template = TEMPLATE)
    public static void editorBlankScore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer player = editorPlayer(level);
        ItemStack blank = new ItemStack(item(SCORE_ITEM));
        ScoreEditorOpener.Prepared p = ScoreEditorOpener.prepare(blank, server);
        check(p != null, "blank score item should open");
        check(p.id() == null, "blank score has no id");
        checkEq(0, p.version(), "blank score version");
        checkEq(EditorDefaults.blankScore(), p.score(), "default score");
        checkEq(List.of(), p.score().validate(), "default score problems");
        checkEq(1, p.score().parts().size(), "default part count");
        checkEq("1", p.score().parts().get(0).name(), "default part name");
        checkEq(StaffType.SINGLE_TREBLE, p.score().parts().get(0).staffType(), "default staff type");
        checkEq(12000, p.score().tempo().initialBpm100(), "default tempo");
        checkEq(List.of(new TimeSigMap.Change(0, 4, 4)), p.score().timeSigs().changes(), "default time signature");
        checkEq(0, p.score().keySigs().fifthsAt(0), "default key");
        check(!blank.hasTag(), "opening a blank score must not change the item");

        player.setItemInHand(InteractionHand.MAIN_HAND, blank);
        Score sent = withParts(p.score(), "Fresh", p.score().parts());
        ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, null, 0, sent);
        check(r.ok(), "save should succeed, got " + r);
        check(r.id() != null, "new id expected");
        checkEq(1, r.version(), "new score version");
        CompoundTag tag = player.getItemInHand(InteractionHand.MAIN_HAND).getTag();
        checkEq(r.id(), tag.getUUID("id"), "item id");
        checkEq(1, tag.getInt("ver"), "item ver");
        checkEq(8, tag.getInt("bps"), "new score bps");
        checkEq("Fresh", tag.getString("title"), "item title");
        ListTag parts = itemParts(player.getItemInHand(InteractionHand.MAIN_HAND));
        checkEq(1, parts.size(), "part count");
        checkEq("1", parts.getCompound(0).getString("name"), "part name");
        check(!parts.getCompound(0).contains("src") && !parts.getCompound(0).contains("blank"), "no markers on a new part");
        check(Files.isRegularFile(scoreFile(server, r.id())), "score file missing");
        checkEq(1, reload(server, r.id()).meta().version(), "stored version");
        helper.succeed();
    }

    /** E6：拒绝：id 不对、物品已不在手上、乐谱不合法；被拒时物品和存储都不变。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveRejected(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        CompoundTag before = h.stack().getTag().copy();
        Score ok = withParts(h.stored(), "X", h.stored().parts());

        ScoreSaveHandler.Result wrongId = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, UUID.randomUUID(), 1, ok);
        check(!wrongId.ok(), "wrong id must be rejected");
        checkEq(ScoreSaveHandler.MSG_WRONG_SCORE, wrongId.messageKey(), "wrong id message");
        ScoreSaveHandler.Result noId = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, null, 0, ok);
        checkEq(ScoreSaveHandler.MSG_WRONG_SCORE, noId.messageKey(), "absent id for a stored score");
        ScoreSaveHandler.Result otherHand = ScoreSaveHandler.apply(player, InteractionHand.OFF_HAND, h.id(), 1, ok);
        checkEq(ScoreSaveHandler.MSG_NOT_HELD, otherHand.messageKey(), "score not in that hand");

        Part a = h.stored().parts().get(0);
        Part badIns = new Part(a.name(), -1, a.staffType(), a.voices(), a.dynamics(), a.hairpins());
        Score invalid = withParts(h.stored(), "X", List.of(badIns, h.stored().parts().get(1)));
        check(!invalid.validate().isEmpty(), "test score should be invalid");
        ScoreSaveHandler.Result inv = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, invalid);
        check(!inv.ok(), "invalid score must be rejected");
        checkEq(ScoreSaveHandler.MSG_INVALID, inv.messageKey(), "invalid message");
        checkEq(before, player.getItemInHand(InteractionHand.MAIN_HAND).getTag(), "item changed by a rejected save");
        checkEq(1, reload(server, h.id()).meta().version(), "stored version changed by a rejected save");

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        ScoreSaveHandler.Result gone = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, ok);
        check(!gone.ok(), "save without the score in hand must be rejected");
        checkEq(ScoreSaveHandler.MSG_NOT_HELD, gone.messageKey(), "not held message");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        checkEq(ScoreSaveHandler.MSG_NOT_HELD,
                ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, ok).messageKey(), "empty hand message");
        checkEq(1, reload(server, h.id()).meta().version(), "stored version after rejections");
        helper.succeed();
    }

    /** E10：拒绝：声部乐器编号超出 Music Maker 乐器表（= 表长、很大的数）；被拒时物品和存储都不变；表内最后一件可以保存。 */
    @GameTest(template = TEMPLATE)
    public static void editorSaveBadInstrument(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer player = editorPlayer(level);
        Held h = holdStored(level, player);
        CompoundTag before = h.stack().getTag().copy();
        int count = MusicMakerInstruments.count();
        check(count > 0, "Music Maker instrument table is empty");
        Part a = h.stored().parts().get(0);
        Part b = h.stored().parts().get(1);
        for (int bad : new int[]{count, 1000}) {
            Part badB = new Part(b.name(), bad, b.staffType(), b.voices(), b.dynamics(), b.hairpins());
            Score sent = withParts(h.stored(), "X", List.of(a, badB));
            checkEq(List.of(), sent.validate(), "score with instrument " + bad + " passes validate()");
            ScoreSaveHandler.Result r = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1, sent);
            check(!r.ok(), "instrument " + bad + " must be rejected");
            checkEq(ScoreSaveHandler.MSG_BAD_INSTRUMENT, r.messageKey(), "bad instrument message");
            checkEq(-1, r.version(), "rejected version");
            checkEq(before, player.getItemInHand(InteractionHand.MAIN_HAND).getTag(), "item changed by a rejected save");
            checkEq(1, reload(server, h.id()).meta().version(), "stored version changed by a rejected save");
        }
        Part lastB = new Part(b.name(), count - 1, b.staffType(), b.voices(), b.dynamics(), b.hairpins());
        ScoreSaveHandler.Result ok = ScoreSaveHandler.apply(player, InteractionHand.MAIN_HAND, h.id(), 1,
                withParts(h.stored(), "X", List.of(a, lastB)));
        check(ok.ok(), "last instrument in the table should be accepted, got " + ok);
        checkEq(count - 1, itemParts(player.getItemInHand(InteractionHand.MAIN_HAND)).getCompound(1).getInt("ins"), "saved ins");
        helper.succeed();
    }

    /** E7：打开：没存过的总谱先存再读；存储里找不到的总谱打不开。 */
    @GameTest(template = TEMPLATE)
    public static void editorOpenPrepare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ItemStack fresh = mergeTwo(server, level).score();
        check(!fresh.getTag().contains("id"), "freshly merged score has no id");
        ScoreEditorOpener.Prepared p = ScoreEditorOpener.prepare(fresh, server);
        check(p != null, "unstored score should be stored and opened");
        check(fresh.getTag().hasUUID("id"), "prepare must store the score");
        checkEq(fresh.getTag().getUUID("id"), p.id(), "prepared id");
        checkEq(1, p.version(), "prepared version");
        checkEq(2, p.score().parts().size(), "prepared part count");

        ItemStack lost = fresh.copy();
        lost.getTag().putUUID("id", UUID.randomUUID()); // 没有对应的存储文件
        check(ScoreEditorOpener.prepare(lost, server) == null, "score without stored data must not open");
        helper.succeed();
    }

    /** E8：网络通道已注册（专用服务器环境里能正常启动 = 没碰到客户端类）；大乐谱的分片传输往返。 */
    @GameTest(template = TEMPLATE)
    public static void editorTransferRoundTrip(GameTestHelper helper) {
        check(EditorNetwork.isRegistered(), "editor channel is not registered");
        Random rnd = new Random(1234);
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < 40000; i++) {
            events.add(ChordEvent.of(i * 120, 120, 1 + rnd.nextInt(127), 36 + rnd.nextInt(60)));
        }
        Score big = new Score(new ScoreMeta("Big", "", 3), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(new Part("Long", 2, StaffType.SINGLE_TREBLE, List.of(new Voice(0, events)))));
        byte[] bytes = ScorePayload.encode(big);
        check(bytes.length > ChunkedTransfer.MAX_CHUNK, "test score should be larger than one chunk, was " + bytes.length);
        List<ChunkedTransfer.Chunk> chunks = ChunkedTransfer.split(5, bytes);
        check(chunks.size() > 1, "expected several chunks");
        ChunkedTransfer.Receiver<String> rx = new ChunkedTransfer.Receiver<>();
        ChunkedTransfer.Completed<String> done = null;
        for (ChunkedTransfer.Chunk c : chunks) {
            check(c.data().length <= ChunkedTransfer.MAX_CHUNK, "chunk too large");
            check(done == null, "completed before the last chunk");
            done = rx.accept("head", c, 0);
        }
        check(done != null, "transfer not completed");
        checkEq("head", done.meta(), "transfer meta");
        checkEq(big, ScorePayload.decode(done.data()), "decoded score");
        helper.succeed();
    }

    /** E9：乐器表：编号 = Items.instruments 下标 = getInstrumentId；音域按八度范围换算。 */
    @GameTest(template = TEMPLATE)
    public static void editorInstruments(GameTestHelper helper) {
        List<EditorHost.InstrumentInfo> list = MusicMakerInstruments.list();
        checkEq(22, list.size(), "instrument count");
        for (int i = 0; i < list.size(); i++) {
            EditorHost.InstrumentInfo info = list.get(i);
            IItemInstrument ins = xerca.xercamusic.common.item.Items.instruments[i];
            checkEq(i, info.id(), "info id");
            checkEq(i, ins.getInstrumentId(), "instrumentId of index " + i);
            checkEq(21 + 12 * ins.getMinOctave(), info.minMidi(), "min midi of " + i);
            checkEq(21 + 12 * ins.getMaxOctave() + 11, info.maxMidi(), "max midi of " + i);
            check(!info.name().isEmpty(), "instrument " + i + " has no name");
        }
        // 吉他：八度 0..6 → 21..104
        checkEq(new EditorHost.InstrumentInfo(0, list.get(0).name(), 21, 104), list.get(0), "guitar");
        helper.succeed();
    }

    // ======================= 播放（PlaybackServer） =======================

    /** 一个声部、一个音：durTicks 个 PPQ tick，120 bpm。 */
    private static Score oneNote(String title, int durTicks) {
        Part p = new Part("P", 14, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, durTicks, 90, 60)))));
        return new Score(new ScoreMeta(title, "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(p));
    }

    /** P1：开始 / 停止 / 是否在播放 / 顶替；找不到的 id 不能开始。 */
    @GameTest(template = TEMPLATE)
    public static void playbackStartStop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        Score s = oneNote("startStop " + UUID.randomUUID(), 480 * 8);
        check(!PlaybackServer.isPlaying(level, pos), "not playing before start");
        checkEq(-1L, PlaybackServer.elapsedTicks(level, pos), "elapsed before start");
        boolean[] called = {false};
        UUID id = PlaybackServer.start(level, pos, s, new int[]{14}, () -> called[0] = true);
        check(PlaybackServer.isPlaying(level, pos), "playing after start");
        checkEq(0L, PlaybackServer.elapsedTicks(level, pos), "elapsed right after start");
        check(!PlaybackServer.isPlaying(level, pos.above()), "other position not playing");
        // 同一内容 → 同一 id
        checkEq(id, PlaybackServer.registerTransient(s), "content id is deterministic");
        // 顶替：旧的回调不调用
        boolean[] called2 = {false};
        check(PlaybackServer.start(level, pos, id, new int[]{-1, 3}, () -> called2[0] = true), "restart by id");
        check(PlaybackServer.isPlaying(level, pos), "still playing after replace");
        check(PlaybackServer.stop(level, pos), "stop returns true");
        check(!PlaybackServer.isPlaying(level, pos), "not playing after stop");
        check(!PlaybackServer.stop(level, pos), "second stop returns false");
        check(!PlaybackServer.start(level, pos, UUID.randomUUID(), new int[]{0}, null), "unknown id cannot start");
        check(!PlaybackServer.isPlaying(level, pos), "unknown id did not start");
        helper.runAfterDelay(12, () -> {
            check(!called[0] && !called2[0], "callbacks must not run after stop / replace");
            helper.succeed();
        });
    }

    /** P2：完成回调在计划长度对应的 tick 数之后触发（1/8 拍号的一小节 = 一个八分音符 @120 bpm = 0.25 s = 5 tick）。 */
    @GameTest(template = TEMPLATE)
    public static void playbackCompletes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        Score full = oneNote("complete " + UUID.randomUUID(), 240);
        Score s = new Score(full.meta(), full.tempo(), new TimeSigMap(List.of(new TimeSigMap.Change(0, 1, 8))),
                full.keySigs(), full.parts());
        checkEq(0.25, PlaybackPlan.of(s, new int[]{14}).durationSeconds(), "plan duration");
        long startTick = helper.getTick();
        long[] doneAt = {-1};
        PlaybackServer.start(level, pos, s, new int[]{14}, () -> {
            doneAt[0] = helper.getTick();
            check(!PlaybackServer.isPlaying(level, pos), "not playing inside the callback");
        });
        helper.runAfterDelay(3, () -> {
            check(doneAt[0] < 0, "completed too early");
            check(PlaybackServer.isPlaying(level, pos), "still playing at tick 3");
        });
        helper.succeedWhen(() -> {
            check(doneAt[0] >= 0, "not completed yet");
            long elapsed = doneAt[0] - startTick;
            check(elapsed >= 4 && elapsed <= 6, "completed after " + elapsed + " ticks, expected 5");
            check(!PlaybackServer.isPlaying(level, pos), "not playing after completion");
        });
    }

    /** P3：给谱规则：正在播放的 id 给；存储里有但没在播放的、不认识的、版本不对的不给。 */
    @GameTest(template = TEMPLATE)
    public static void playbackServeRule(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        UUID stored = UUID.randomUUID();
        Score s = oneNote("serve " + stored, 480 * 8);
        check(ScoreStorage.get(server).save(stored, s), "save stored score");
        checkEq(null, PlaybackServer.findServable(stored, 1), "stored but not playing: refused");
        checkEq(null, PlaybackServer.findServable(UUID.randomUUID(), 1), "unknown id: refused");
        check(PlaybackServer.start(level, pos, stored, new int[]{14}, null), "start stored score");
        check(PlaybackServer.findServable(stored, 1) == s, "playing id: served");
        checkEq(null, PlaybackServer.findServable(stored, 2), "playing id, wrong version: refused");
        PlaybackServer.stop(level, pos);
        checkEq(null, PlaybackServer.findServable(stored, 1), "stopped: refused again");
        // 临时总谱：登记了就给（不用在播放）
        Score t = oneNote("transient " + stored, 480);
        UUID tid = PlaybackServer.registerTransient(t);
        check(PlaybackServer.findServable(tid, 1) == t, "transient: served");
        checkEq(null, PlaybackServer.findServable(tid, 5), "transient, wrong version: refused");
        helper.succeed();
    }

    /** P4：原版乐谱 → 临时的一个声部总谱（id 由乐谱 id + 版本决定，有缓存，可以播放和给谱）。 */
    @GameTest(template = TEMPLATE)
    public static void playbackLegacySheet(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        UUID sheetId = seed(server, NOTES_A);
        ItemStack sheet = sheet(sheetTag(sheetId, "Legacy", 8, 14));
        LegacySheetScores.Result r = LegacySheetScores.fromSheet(sheet, server);
        check(r != null, "written sheet converts");
        checkEq(LegacySheetScores.scoreIdFor(sheetId, 1), r.id(), "deterministic id");
        checkEq(1, r.score().parts().size(), "one part");
        Part p = r.score().parts().get(0);
        checkEq(14, p.defaultInstrument(), "default instrument from prevIns");
        List<ScoreTimeline.SoundingNote> ns = ScoreTimeline.soundingNotes(p, r.score().tempo());
        checkEq(NOTES_A.size(), ns.size(), "sounding notes");
        // 8 格/秒：格 t → t/8 秒；第 3 个音（格 8，长 8）= 1.0..2.0 s
        ScoreTimeline.SoundingNote third = ns.stream().filter(n -> n.midi() == 64 && n.startTick() > 0
                && n.startSec() < 1.5).findFirst().orElseThrow();
        checkEq(1.0, Math.round(third.startSec() * 1000) / 1000.0, "third note start");
        checkEq(2.0, Math.round(third.endSec() * 1000) / 1000.0, "third note end");
        checkEq(80, third.velocity(), "third note velocity");
        check(PlaybackServer.findServable(r.id(), r.score().meta().version()) == r.score(), "registered as transient");
        LegacySheetScores.Result again = LegacySheetScores.fromSheet(sheet, server);
        check(again != null && again.score() == r.score(), "second call hits the cache");
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        check(PlaybackServer.start(level, pos, r.id(), new int[]{9}, null), "start legacy score");
        PlaybackServer.stop(level, pos);
        // 服务端没有数据的乐谱、空白乐谱、别的物品
        checkEq(null, LegacySheetScores.fromSheet(sheet(sheetTag(UUID.randomUUID(), "Missing", 8, 0)), server),
                "missing sheet data");
        checkEq(null, LegacySheetScores.fromSheet(blankSheet(), server), "blank sheet");
        checkEq(null, LegacySheetScores.fromSheet(new ItemStack(Items.BOOK), server), "not a sheet");
        helper.succeed();
    }
}
