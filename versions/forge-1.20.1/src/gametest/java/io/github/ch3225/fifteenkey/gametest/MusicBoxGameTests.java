package io.github.ch3225.fifteenkey.gametest;

import com.mojang.authlib.GameProfile;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxNetwork;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxStaging;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlock;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxMenu;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRules;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import io.github.ch3225.fifteenkey.score.CreativeTabs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 合奏音乐盒（fifteen_key_ensemble:music_box）的服务端自动测试。与 {@link ScoreGameTests} 同一个命名空间、同一个空结构模板。
 *
 * <p>每个测试自己的 FakePlayer、自己存的总谱（随机 id），播放用到的位置在测试结束前停掉。
 * 乐器编号：吉他 0、小提琴 9、大提琴 10、钢琴 14。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class MusicBoxGameTests {
    private static final String TEMPLATE = "empty";
    /** 很长的音（够测试期间一直在播放）：120 bpm 下 40 拍 = 20 秒。 */
    private static final int LONG = 480 * 40;

    // ======================= 工具 =======================

    static void check(boolean ok, String message) {
        if (!ok) {
            throw new GameTestAssertException(message);
        }
    }

    static void checkEq(Object expected, Object actual, String what) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new GameTestAssertException(what + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static Item item(String id) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        check(item != null && item != Items.AIR, "item " + id + " is not registered");
        return item;
    }

    static ItemStack guitar() {
        return new ItemStack(item("xercamusic:guitar"));
    }

    static ItemStack violin() {
        return new ItemStack(item("xercamusic:violin"));
    }

    static ItemStack cello() {
        return new ItemStack(item("xercamusic:cello"));
    }

    static FakePlayer player(ServerLevel level) {
        return FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "fke_box"));
    }

    /** n 个声部、每个声部一个音（长 durTicks 个 PPQ tick，120 bpm）的总谱，存进 ScoreStorage，返回带 id 的物品。 */
    static ItemStack storedScore(MinecraftServer server, int n, int durTicks) {
        int[] defaults = {14, 10, 9, 0, 11, 12};
        List<Part> parts = new ArrayList<>();
        ListTag itemParts = new ListTag();
        for (int i = 0; i < n; i++) {
            int ins = defaults[i % defaults.length];
            parts.add(new Part("P" + (i + 1), ins, StaffType.SINGLE_TREBLE,
                    List.of(new Voice(0, List.of(ChordEvent.of(0, durTicks, 90, 60 + i))))));
            CompoundTag p = new CompoundTag();
            p.putString(ScoreItem.PART_NAME, "P" + (i + 1));
            p.putInt(ScoreItem.PART_INS, ins);
            p.putInt(ScoreItem.PART_NOTES, 1);
            itemParts.add(p);
        }
        UUID id = UUID.randomUUID();
        Score score = new Score(new ScoreMeta("Box " + id, "", 1), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, parts);
        check(ScoreStorage.get(server).save(id, score), "save score");
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, "Box");
        tag.putInt(ScoreItem.KEY_BPS, 8);
        tag.put(ScoreItem.KEY_PARTS, itemParts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    /** 已写的 Music Maker 乐谱（数据写进 MusicManager；seed = false 时不写数据 = 服务端读不出来）。 */
    static ItemStack writtenSheet(MinecraftServer server, boolean seed) {
        UUID id = UUID.randomUUID();
        if (seed) {
            List<NoteEvent> events = List.of(new NoteEvent((byte) 60, (short) 0, (byte) 80, (byte) 8),
                    new NoteEvent((byte) 64, (short) 8, (byte) 80, (byte) 8));
            MusicManager.setMusicData(id, 1, new ArrayList<>(events), server);
        }
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putInt("ver", 1);
        t.putByte("bps", (byte) 8);
        t.putString("title", "Sheet");
        t.putByte("prevIns", (byte) 9);
        t.putInt("generation", 1);
        t.putString("author", "Tester");
        ItemStack s = new ItemStack(item("xercamusic:music_sheet"));
        s.setTag(t);
        return s;
    }

    private static BlockState boxState(Direction facing) {
        return MusicBoxRegistry.BLOCK.get().defaultBlockState().setValue(MusicBoxBlock.FACING, facing);
    }

    static MusicBoxBlockEntity placeBox(GameTestHelper helper, BlockPos rel, Direction facing) {
        helper.setBlock(rel, boxState(facing));
        BlockPos abs = helper.absolutePos(rel);
        check(helper.getLevel().getBlockEntity(abs) instanceof MusicBoxBlockEntity, "box block entity at " + abs);
        return (MusicBoxBlockEntity) helper.getLevel().getBlockEntity(abs);
    }

    static MusicBoxMenu menu(MusicBoxBlockEntity be, Player player) {
        return (MusicBoxMenu) be.createMenu(1, player.getInventory(), player);
    }

    private static boolean playing(ServerLevel level, BlockPos abs) {
        return PlaybackServer.isPlaying(level, abs);
    }

    private static boolean stateFlag(ServerLevel level, BlockPos abs, net.minecraft.world.level.block.state.properties.BooleanProperty p) {
        BlockState s = level.getBlockState(abs);
        check(s.is(MusicBoxRegistry.BLOCK.get()), "music box expected at " + abs + ", found " + s);
        return s.getValue(p);
    }

    private static List<ItemEntity> itemsAround(ServerLevel level, BlockPos abs) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(2));
    }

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

    // ======================= 测试 =======================

    /** 从头开始前面的两个空小节（决策 #66）：这些测试的总谱 120 bpm、4/4，一小节 40 tick，两小节 = 80 tick。 */
    private static final int LEAD = 80;
    /** 这些测试的总谱一小节的长度（服务端 tick）。 */
    private static final int MEASURE = 40;

    /** MB20：界面 ▶ 从停止开始：前面两个空小节（进度从 −80 起），状态照常是“在播放”；停止后再 ▶ 仍有。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void mbLeadInOnPlay(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        be.inventory().setItem(0, storedScore(level.getServer(), 1, LONG));
        be.inventory().setItem(1, guitar());
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        checkEq((long) -LEAD, PlaybackServer.elapsedTicks(level, abs), "one empty measure ahead");
        check(stateFlag(level, abs, MusicBoxBlock.PLAYING), "playing during the empty measure");
        checkEq(MusicBoxBlockEntity.STATUS_PLAYING, m.status(), "status during the empty measure");
        helper.startSequence()
                .thenIdle(10)
                .thenExecute(() -> {
                    be.pause(); // 在空小节里暂停
                    checkEq(MusicBoxBlockEntity.STATUS_PAUSED, be.status(), "paused in the empty measure");
                    checkEq(0L, be.pausedTicks(), "nothing played yet");
                    be.play();
                    checkEq((long) -LEAD, PlaybackServer.elapsedTicks(level, abs), "restarts with the empty measure");
                })
                .thenIdle(LEAD + 10)
                .thenExecute(() -> {
                    be.pause();
                    long at = be.pausedTicks();
                    check(at > 0, "paused in the music: " + at);
                    be.play();
                    checkEq(at, PlaybackServer.elapsedTicks(level, abs), "resume has no empty measure");
                    be.stop();
                })
                .thenSucceed();
    }

    /** 按小节跳：停着时跳 = 停在那里（第一小节 = 停止），▶ 从那里开始；播放中跳 = 立刻从那里接着放。 */
    @GameTest(template = TEMPLATE)
    public static void mbSeekByMeasure(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        checkEq(0, m.measureCount(), "no score, no measures");
        be.inventory().setItem(0, storedScore(level.getServer(), 1, LONG));
        be.inventory().setItem(1, guitar());
        int n = m.measureCount();
        check(n >= 2, "measures: " + n);
        m.seek(n + 5);
        checkEq(MusicBoxBlockEntity.STATUS_PAUSED, m.status(), "waits at the last measure");
        checkEq(n - 1, m.measure(), "clamped to the last measure");
        checkEq((long) MEASURE * (n - 1), be.pausedTicks(), "at its beginning");
        m.seek(0);
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "the first measure is the stopped state");
        m.seek(1);
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        checkEq((long) MEASURE, PlaybackServer.elapsedTicks(level, abs), "plays from the second measure");
        m.seek(0);
        check(be.isPlaying(), "still playing after a jump");
        checkEq(0L, PlaybackServer.elapsedTicks(level, abs), "jumped back, no empty measure");
        be.stop();
        helper.succeed();
    }

    /** MB21：红石上升沿从停止开始同样有空小节；节拍器用的 start(long) 不加。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void mbLeadInOnRedstone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos power = BlockPos.ZERO.above();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        be.inventory().setItem(0, storedScore(level.getServer(), 1, LONG));
        be.inventory().setItem(1, guitar());
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(-12), "metronome start");
        checkEq(-12L, PlaybackServer.elapsedTicks(level, abs), "metronome start: only its own count-in");
        be.stop();
        helper.startSequence()
                .thenExecute(() -> helper.setBlock(power, Blocks.REDSTONE_BLOCK))
                .thenIdle(3)
                .thenExecute(() -> {
                    long at = PlaybackServer.elapsedTicks(level, abs);
                    check(at >= -LEAD && at <= -LEAD + 4, "redstone start has the empty measure: " + at);
                    be.stop();
                })
                .thenSucceed();
    }

    /** MB1：方块、物品、方块实体、界面已注册；战利品表已加载；斧子是合适的工具。 */
    @GameTest(template = TEMPLATE)
    public static void mbRegistration(GameTestHelper helper) {
        ResourceLocation id = new ResourceLocation("fifteen_key_ensemble", "music_box");
        checkEq(MusicBoxRegistry.BLOCK.get(), ForgeRegistries.BLOCKS.getValue(id), "block");
        checkEq(MusicBoxRegistry.ITEM.get(), ForgeRegistries.ITEMS.getValue(id), "item");
        check(ForgeRegistries.BLOCK_ENTITY_TYPES.containsKey(id), "block entity type");
        check(ForgeRegistries.MENU_TYPES.containsKey(id), "menu type");
        LootTable loot = helper.getLevel().getServer().getLootData()
                .getLootTable(new ResourceLocation("fifteen_key_ensemble", "blocks/music_box"));
        check(loot != LootTable.EMPTY, "loot table fifteen_key_ensemble:blocks/music_box missing");
        check(boxState(Direction.NORTH).is(BlockTags.MINEABLE_WITH_AXE), "mineable/axe tag");
        helper.succeed();
    }

    /** MB2：格子规则：谱子格收总谱（有声部）/ 已写乐谱，不收空白乐谱、空白总谱、书、乐器；乐器格只在能用时收乐器。 */
    @GameTest(template = TEMPLATE)
    public static void mbSlotRules(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        MusicBoxMenu m = menu(be, p);
        Slot s0 = m.getSlot(0);
        ItemStack score3 = storedScore(server, 3, LONG);
        ItemStack sheet = writtenSheet(server, true);
        check(s0.mayPlace(score3), "score slot accepts a 3-part score");
        check(s0.mayPlace(sheet), "score slot accepts a written sheet");
        check(!s0.mayPlace(new ItemStack(item("xercamusic:music_sheet"))), "blank sheet rejected");
        check(!s0.mayPlace(new ItemStack(ScoreRegistry.SCORE.get())), "blank score rejected");
        check(!s0.mayPlace(new ItemStack(Items.BOOK)), "book rejected");
        check(!s0.mayPlace(guitar()), "instrument rejected in score slot");
        checkEq(1, s0.getMaxStackSize(), "score slot max stack");
        // 空：没有能用的乐器格
        for (int i = 1; i <= MusicBoxRules.MAX_PARTS; i++) {
            check(!m.getSlot(i).mayPlace(guitar()), "slot " + i + " must not accept with no score");
            check(!m.getSlot(i).isActive(), "slot " + i + " hidden with no score");
        }
        // 原版乐谱：一格
        be.inventory().setItem(0, sheet.copy());
        check(m.getSlot(1).mayPlace(guitar()), "sheet: slot 1 accepts guitar");
        check(!m.getSlot(2).mayPlace(guitar()), "sheet: slot 2 rejects");
        check(!m.getSlot(1).mayPlace(new ItemStack(Items.BOOK)), "book is not an instrument");
        check(!m.getSlot(1).mayPlace(new ItemStack(item("xercamusic:harp_mc"))), "harp_mc is not in the instrument table");
        check(!m.getSlot(1).mayPlace(sheet), "sheet is not an instrument");
        checkEq(1, m.getSlot(1).getMaxStackSize(), "instrument slot max stack");
        // 三声部总谱：三格
        be.inventory().setItem(0, score3.copy());
        for (int i = 1; i <= 3; i++) {
            check(m.getSlot(i).mayPlace(cello()), "score: slot " + i + " accepts cello");
        }
        check(!m.getSlot(4).mayPlace(cello()), "score: slot 4 rejects");
        // 换成原版乐谱后（只有 1 个声部），第 3 格里的乐器没有对应声部了：搬进暂存区（决策 #13），不再留在红色格子里
        be.inventory().setItem(3, guitar());
        be.inventory().setItem(0, sheet.copy());
        Slot s3 = m.getSlot(3);
        check(be.inventory().getItem(3).isEmpty(), "slot 3 emptied: " + be.inventory().getItem(3));
        check(!s3.isActive(), "slot 3 hidden");
        check(!s3.mayPlace(cello()), "slot 3 accepts nothing");
        check(be.staging().getItem(0).is(item("xercamusic:guitar")), "guitar moved into staging: " + be.staging().getItem(0));
        // 暂存区不空：谱子格不收新的（点击路径的 mayPlace）
        check(!s0.mayPlace(score3), "score slot refuses while staging is not empty");
        helper.succeed();
    }

    /** MB3：能用的乐器格数：三声部总谱 3、原版乐谱 1、空 0。 */
    @GameTest(template = TEMPLATE)
    public static void mbUsableCount(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        MusicBoxMenu m = menu(be, player(level));
        checkEq(0, m.usableSlots(), "empty");
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        checkEq(3, m.usableSlots(), "3-part score");
        be.inventory().setItem(0, writtenSheet(server, true));
        checkEq(1, m.usableSlots(), "sheet");
        checkEq(18, MusicBoxRules.usableSlots(storedScore(server, 20, 480)), "20-part score is capped at 18");
        helper.succeed();
    }

    /** MB4：每个声部的乐器：按格子位置，重复和空格都照放；多余格子里的不算。 */
    @GameTest(template = TEMPLATE)
    public static void mbInstrumentArray(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        check(MusicBoxRules.instrumentsOfParts(be.inventory()).length == 0, "empty box: no parts");
        check(!MusicBoxRules.hasSomethingToPlay(be.inventory()), "empty box: nothing to play");
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        be.inventory().setItem(3, guitar());
        be.inventory().setItem(5, cello()); // 第 5 格没有对应声部
        checkEq("[0, -1, 0]", Arrays.toString(MusicBoxRules.instrumentsOfParts(be.inventory())), "score instruments");
        be.inventory().setItem(0, writtenSheet(server, true));
        be.inventory().setItem(1, cello());
        checkEq("[10]", Arrays.toString(MusicBoxRules.instrumentsOfParts(be.inventory())), "sheet instruments");
        helper.succeed();
    }

    /** MB5：界面按钮开始 / 停止（总谱和原版乐谱），方块状态 playing 与界面状态跟着变。 */
    @GameTest(template = TEMPLATE)
    public static void mbButtonStartStop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        be.inventory().setItem(3, cello());
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "status before start");
        check(m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY), "button handled");
        check(playing(level, abs), "playing after ▶");
        check(stateFlag(level, abs, MusicBoxBlock.PLAYING), "block state playing");
        checkEq(MusicBoxBlockEntity.STATUS_PLAYING, m.status(), "status playing");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_STOP);
        check(!playing(level, abs), "stopped after ■");
        check(!stateFlag(level, abs, MusicBoxBlock.PLAYING), "block state not playing");
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "status stopped");
        // 原版乐谱 + 一件乐器
        be.inventory().setItem(3, ItemStack.EMPTY);
        be.inventory().setItem(0, writtenSheet(server, true));
        be.inventory().setItem(1, violin());
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        check(playing(level, abs), "sheet playing");
        be.stop();
        check(!playing(level, abs), "sheet stopped");
        helper.succeed();
    }

    /** MB6：没有可放的就不开始，状态说明原因：没谱子 / 没乐器 / 读不出来。 */
    @GameTest(template = TEMPLATE)
    public static void mbRefusal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        check(!playing(level, abs), "empty box must not play");
        checkEq(MusicBoxBlockEntity.STATUS_NO_SCORE, m.status(), "status no score");
        be.inventory().setItem(5, guitar()); // 没有谱子时乐器格不能用：乐器被搬进暂存区，不算
        checkEq(MusicBoxBlockEntity.StartResult.NO_SCORE, be.start(), "start with no score");
        checkEq(MusicBoxBlockEntity.STATUS_STAGING, m.status(), "staged instrument: status asks to take it out first");
        be.staging().setItem(0, ItemStack.EMPTY); // 取走它（下面还要放谱子）
        be.inventory().setItem(5, ItemStack.EMPTY);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        checkEq(MusicBoxBlockEntity.StartResult.NO_INSTRUMENT, be.start(), "start with no instrument");
        checkEq(MusicBoxBlockEntity.STATUS_NO_INSTRUMENT, m.status(), "status no instrument");
        check(!playing(level, abs), "no instrument: not playing");
        be.inventory().setItem(0, writtenSheet(server, false));
        be.inventory().setItem(1, guitar());
        checkEq(MusicBoxBlockEntity.StartResult.UNREADABLE, be.start(), "sheet without server data");
        checkEq(MusicBoxBlockEntity.STATUS_UNREADABLE, m.status(), "status unreadable");
        check(!playing(level, abs), "unreadable: not playing");
        be.inventory().setItem(1, cello());
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "content change clears 'unreadable'");
        helper.succeed();
    }

    /** MB7：播放中格子内容变了就停止；没变的 setChanged 不停。 */
    @GameTest(template = TEMPLATE)
    public static void mbChangeStops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start");
        be.inventory().setChanged();
        check(playing(level, abs), "setChanged without a change keeps playing");
        m.getSlot(2).set(cello());
        check(!playing(level, abs), "adding an instrument stops");
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "restart");
        m.getSlot(2).remove(1);
        check(!playing(level, abs), "removing an instrument stops");
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "restart 2");
        m.getSlot(0).set(writtenSheet(server, true));
        check(!playing(level, abs), "swapping the score stops");
        check(!stateFlag(level, abs, MusicBoxBlock.PLAYING), "block state follows");
        helper.succeed();
    }

    /**
     * MB8：红石（原版语义，决策 #12 起）：上升沿切换播放 / 暂停，下降沿不做事；没有可放的东西时不消耗上升沿，
     * 有信号时再放进东西就开始。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void mbRedstone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos rel = BlockPos.ZERO;
        BlockPos power = rel.above();
        MusicBoxBlockEntity be = placeBox(helper, rel, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        ItemStack score = storedScore(server, 3, LONG);
        be.inventory().setItem(0, score.copy());
        be.inventory().setItem(2, cello());
        helper.startSequence()
                .thenExecute(() -> helper.setBlock(power, Blocks.REDSTONE_BLOCK))
                .thenIdle(3)
                .thenExecute(() -> {
                    check(stateFlag(level, abs, MusicBoxBlock.POWERED), "powered");
                    check(playing(level, abs), "rising edge starts");
                    helper.setBlock(power, Blocks.AIR);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(!stateFlag(level, abs, MusicBoxBlock.POWERED), "unpowered");
                    check(playing(level, abs), "falling edge does nothing");
                    helper.setBlock(power, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(!playing(level, abs), "second rising edge pauses");
                    check(be.pausedTicks() >= 0, "paused position kept: " + be.pausedTicks());
                    checkEq(MusicBoxBlockEntity.STATUS_PAUSED, be.status(), "status paused");
                    helper.setBlock(power, Blocks.AIR);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    be.inventory().setItem(0, ItemStack.EMPTY);
                    be.inventory().setItem(2, ItemStack.EMPTY);
                    helper.setBlock(power, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(!playing(level, abs), "empty box ignores the signal");
                    be.inventory().setItem(0, score.copy());
                    be.inventory().setItem(1, guitar());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(playing(level, abs), "contents added while powered: the pending rising edge starts it");
                    be.stop();
                })
                .thenSucceed();
    }

    /** MB9：自然播完：playing 复位，向右侧（facing 的顺时针一侧）输出约 10 tick 的信号，其它面不输出。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void mbNaturalEnd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        BlockPos right = abs.relative(Direction.NORTH.getClockWise()); // 东
        BlockPos left = abs.relative(Direction.NORTH.getCounterClockWise());
        be.inventory().setItem(0, storedScore(server, 1, 240)); // 一个八分音符，播到小节末尾 = 2 秒 = 40 tick
        be.inventory().setItem(1, guitar());
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start");
        long[] endedAt = {-1};
        helper.startSequence()
                .thenIdle(LEAD)
                .thenExecute(() -> {
                    check(playing(level, abs), "the empty measure comes first");
                    check(!stateFlag(level, abs, MusicBoxBlock.POWERING), "no pulse yet");
                })
                .thenWaitUntil(() -> check(!playing(level, abs), "still playing"))
                .thenExecute(() -> {
                    endedAt[0] = helper.getTick();
                    check(endedAt[0] >= LEAD + 39 && endedAt[0] <= LEAD + 42, "ends after the empty measure + one measure: " + endedAt[0]);
                    check(!stateFlag(level, abs, MusicBoxBlock.PLAYING), "playing reset on natural end");
                    check(stateFlag(level, abs, MusicBoxBlock.POWERING), "powering after natural end");
                    check(level.hasNeighborSignal(right), "right side receives the pulse");
                    check(!level.hasNeighborSignal(left), "left side receives nothing");
                    check(!level.hasNeighborSignal(abs.above()), "top receives nothing");
                })
                .thenIdle(13)
                .thenExecute(() -> {
                    check(!stateFlag(level, abs, MusicBoxBlock.POWERING), "pulse ended");
                    check(!level.hasNeighborSignal(right), "right side no longer powered");
                })
                .thenSucceed();
    }

    /** MB10：方块状态 playing 每 tick 与播放引擎核对（服务器重启 / 区块重新加载后的情形）。 */
    @GameTest(template = TEMPLATE)
    public static void mbStateResync(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        // 存档里是 playing=true，但引擎里没有（服务器重启）
        level.setBlock(abs, level.getBlockState(abs).setValue(MusicBoxBlock.PLAYING, true), Block.UPDATE_CLIENTS);
        ItemStack score = storedScore(server, 1, LONG);
        UUID id = score.getTag().getUUID(ScoreItem.KEY_ID);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    check(!stateFlag(level, abs, MusicBoxBlock.PLAYING), "stale playing=true corrected");
                    // 引擎里在播放、方块状态是 false（区块卸载期间开始 / 重新加载）
                    check(PlaybackServer.start(level, abs, id, new int[]{0}, null), "engine start");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(stateFlag(level, abs, MusicBoxBlock.PLAYING), "playing=true taken from the engine");
                    PlaybackServer.stop(level, abs);
                })
                .thenIdle(2)
                .thenExecute(() -> check(!stateFlag(level, abs, MusicBoxBlock.PLAYING), "reset after engine stop"))
                .thenSucceed();
    }

    /** MB11：破坏：停止播放，掉出方块本身和格子里的全部东西。 */
    @GameTest(template = TEMPLATE)
    public static void mbBreakDrops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        itemsAround(level, abs).forEach(ItemEntity::discard);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        be.inventory().setItem(2, cello());
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start");
        check(level.destroyBlock(abs, true), "destroyed");
        check(!playing(level, abs), "breaking stops playback");
        List<String> dropped = new ArrayList<>();
        for (ItemEntity e : itemsAround(level, abs)) {
            dropped.add(ForgeRegistries.ITEMS.getKey(e.getItem().getItem()).toString());
            e.discard();
        }
        dropped.sort(null);
        checkEq("[fifteen_key_ensemble:music_box, fifteen_key_ensemble:score, xercamusic:cello, xercamusic:guitar]", dropped.toString(), "drops");
        helper.succeed();
    }

    /** MB12：右键原版音乐盒：就地换成我们的（朝向保留），乐谱和乐器搬进来，打开我们的界面；手里的乐器没被塞进去。 */
    @GameTest(template = TEMPLATE)
    public static void mbTakeover(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos abs = helper.absolutePos(BlockPos.ZERO);
        itemsAround(level, abs).forEach(ItemEntity::discard);
        level.setBlock(abs, xerca.xercamusic.common.block.Blocks.MUSIC_BOX.get().defaultBlockState()
                .setValue(BlockMusicBox.FACING, Direction.EAST), Block.UPDATE_ALL);
        check(level.getBlockEntity(abs) instanceof TileEntityMusicBox, "original block entity");
        TileEntityMusicBox te = (TileEntityMusicBox) level.getBlockEntity(abs);
        ItemStack sheet = writtenSheet(server, true);
        te.setSheetStack(sheet.copy(), false);
        te.setInstrument(item("xercamusic:violin"));
        FakePlayer p = player(level);
        p.setItemInHand(InteractionHand.MAIN_HAND, cello());
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs).add(0, 0.5, 0), Direction.UP, abs, false);
        InteractionResult r = p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        check(r.consumesAction(), "interaction consumed: " + r);
        BlockState st = level.getBlockState(abs);
        check(st.is(MusicBoxRegistry.BLOCK.get()), "replaced by ours: " + st);
        checkEq(Direction.EAST, st.getValue(MusicBoxBlock.FACING), "facing kept");
        check(level.getBlockEntity(abs) instanceof MusicBoxBlockEntity, "our block entity");
        MusicBoxBlockEntity be = (MusicBoxBlockEntity) level.getBlockEntity(abs);
        check(ItemStack.matches(sheet, be.inventory().getItem(0)), "sheet moved: " + be.inventory().getItem(0));
        check(be.inventory().getItem(1).is(item("xercamusic:violin")), "instrument moved: " + be.inventory().getItem(1));
        check(p.getMainHandItem().is(item("xercamusic:cello")), "held instrument not inserted anywhere");
        check(itemsAround(level, abs).isEmpty(), "nothing ejected");
        check(p.containerMenu instanceof MusicBoxMenu, "our menu opened: " + p.containerMenu);
        p.closeContainer();
        helper.succeed();
    }

    /** MB13：放下原版音乐盒 → 放下的是我们的。 */
    @GameTest(template = TEMPLATE)
    public static void mbPlaceOriginal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(BlockPos.ZERO);
        level.setBlock(base, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(base.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        FakePlayer p = player(level);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:music_box")));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(base).add(0, 0.5, 0), Direction.UP, base, false);
        InteractionResult r = p.getMainHandItem().useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, hit));
        check(r.consumesAction(), "placed: " + r);
        BlockState st = level.getBlockState(base.above());
        check(st.is(MusicBoxRegistry.BLOCK.get()), "ours placed instead: " + st);
        checkEq(p.getDirection(), st.getValue(MusicBoxBlock.FACING), "facing = player's horizontal direction");
        check(level.getBlockEntity(base.above()) instanceof MusicBoxBlockEntity, "our block entity");
        helper.succeed();
    }

    /** MB14：两个无序合成：Music Maker 音乐盒 ⇄ 合奏音乐盒。 */
    @GameTest(template = TEMPLATE)
    public static void mbRecipes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Optional<CraftingRecipe> a = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                grid(ItemStack.EMPTY, new ItemStack(item("xercamusic:music_box"))), level);
        check(a.isPresent(), "recipe for xercamusic:music_box → ours");
        check(a.get().assemble(grid(new ItemStack(item("xercamusic:music_box"))), server.registryAccess())
                .is(MusicBoxRegistry.ITEM.get()), "result is ours");
        Optional<CraftingRecipe> b = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                grid(new ItemStack(MusicBoxRegistry.ITEM.get())), level);
        check(b.isPresent(), "recipe for ours → xercamusic:music_box");
        check(b.get().assemble(grid(new ItemStack(MusicBoxRegistry.ITEM.get())), server.registryAccess())
                .is(item("xercamusic:music_box")), "result is Music Maker's");
        helper.succeed();
    }

    /** MB15：Shift 点击：总谱 → 谱子格；乐器 → 第一个空着的能用乐器格（可以重复）；放不进去的在背包 / 快捷栏之间移动；盒子里的 → 背包。 */
    @GameTest(template = TEMPLATE)
    public static void mbShiftClick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        MusicBoxMenu m = menu(be, p);
        var inv = p.getInventory();
        inv.clearContent();
        ItemStack score = storedScore(server, 3, LONG);
        inv.setItem(9, score.copy());     // 菜单 19
        inv.setItem(10, guitar());        // 20
        inv.setItem(11, cello());         // 21
        inv.setItem(12, new ItemStack(Items.BOOK)); // 22
        inv.setItem(13, guitar());        // 23
        inv.setItem(14, guitar());        // 24
        inv.setItem(0, writtenSheet(server, true)); // 快捷栏 0 = 菜单 46
        // 乐器先于谱子：没有能用的格子 → 移到快捷栏
        m.quickMoveStack(p, 20);
        check(be.inventory().getItem(1).isEmpty(), "no usable slot yet");
        check(inv.getItem(1).is(item("xercamusic:guitar")), "guitar moved to the hotbar instead");
        m.quickMoveStack(p, 19);
        check(ItemStack.matches(score, be.inventory().getItem(0)), "score → score slot");
        check(inv.getItem(9).isEmpty(), "score left the inventory");
        m.quickMoveStack(p, 21);
        check(be.inventory().getItem(1).is(item("xercamusic:cello")), "cello → slot 1");
        m.quickMoveStack(p, 23);
        check(be.inventory().getItem(2).is(item("xercamusic:guitar")), "guitar → slot 2");
        m.quickMoveStack(p, 47); // 快捷栏 1 里的吉他
        check(be.inventory().getItem(3).is(item("xercamusic:guitar")), "second guitar → slot 3 (duplicates allowed)");
        m.quickMoveStack(p, 24);
        check(be.inventory().getItem(4).isEmpty(), "slot 4 is not usable for a 3-part score");
        check(inv.getItem(14).isEmpty() && countOf(inv, "xercamusic:guitar") == 1, "third guitar moved to the hotbar");
        m.quickMoveStack(p, 46); // 原版乐谱：谱子格已占 → 快捷栏 → 背包
        check(ItemStack.matches(score, be.inventory().getItem(0)), "score slot unchanged");
        check(inv.getItem(0).isEmpty(), "sheet left hotbar 0");
        m.quickMoveStack(p, 22); // 书 → 快捷栏
        check(inv.getItem(12).isEmpty(), "book moved to the hotbar");
        m.quickMoveStack(p, 1); // 盒子里的大提琴 → 背包
        check(be.inventory().getItem(1).isEmpty(), "cello left the box");
        checkEq(1, countOf(inv, "xercamusic:cello"), "cello back in the inventory");
        helper.succeed();
    }

    // ======================= 决策 #13：暂存区、声部音量 / 开关、创造栏 =======================

    private static String idOf(ItemStack s) {
        return String.valueOf(ForgeRegistries.ITEMS.getKey(s.getItem()));
    }

    /** MB16：拿走谱子 → 声部格里的乐器全部搬进暂存区；在播放就停；状态说明要先取走暂存区的乐器。 */
    @GameTest(template = TEMPLATE)
    public static void mbStagingOnRemoval(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        ItemStack score = storedScore(server, 3, LONG);
        be.inventory().setItem(0, score);
        be.inventory().setItem(1, guitar());
        be.inventory().setItem(2, violin());
        be.inventory().setItem(3, cello());
        check(be.staging().isEmpty(), "staging empty while the score is in");
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start");
        ItemStack before = score.copy(); // 取出时 split 会把原对象减到 0，要拿副本比较
        ItemStack taken = m.getSlot(0).remove(1); // 玩家把谱子拿走（点击路径）
        check(ItemStack.matches(before, taken), "the score came out");
        check(!playing(level, abs), "removing the score stops playback");
        for (int i = 1; i <= 3; i++) {
            check(be.inventory().getItem(i).isEmpty(), "part slot " + i + " emptied");
        }
        List<String> staged = new ArrayList<>();
        for (int i = 0; i < MusicBoxStaging.SIZE; i++) {
            if (!be.staging().getItem(i).isEmpty()) {
                staged.add(idOf(be.staging().getItem(i)));
            }
        }
        staged.sort(null);
        checkEq("[xercamusic:cello, xercamusic:guitar, xercamusic:violin]", staged.toString(), "instruments in staging");
        checkEq(MusicBoxBlockEntity.STATUS_STAGING, m.status(), "status asks to take the staged instruments out");
        // 界面里的暂存格显示的就是它们（可以取）
        Slot first = m.getSlot(MusicBoxMenu.STAGING_START);
        check(first.hasItem() && first.mayPickup(p), "staging slot 0 shows an instrument that can be taken");
        helper.succeed();
    }

    /** MB17：暂存区不空时谱子格不收新谱子（点击 / Shift 点击都不行）；手动放不进暂存区；取空后又能放。 */
    @GameTest(template = TEMPLATE)
    public static void mbInsertRefusedWhileStaging(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        MusicBoxMenu m = menu(be, p);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        m.getSlot(0).remove(1);
        check(!be.staging().isEmpty(), "guitar is staged");
        ItemStack next = storedScore(server, 3, LONG);
        check(!m.getSlot(0).mayPlace(next), "score slot refuses a new score (click path)");
        check(!be.inventory().canPlaceItem(0, next), "container refuses a new score");
        check(!m.getSlot(0).mayPlace(writtenSheet(server, true)), "score slot refuses a written sheet too");
        // Shift 点击：背包里的谱子进不了谱子格，只在背包 / 快捷栏之间移动
        var inv = p.getInventory();
        inv.clearContent();
        inv.setItem(9, next.copy()); // 菜单 19
        m.quickMoveStack(p, MusicBoxMenu.INV_START);
        check(be.inventory().getItem(0).isEmpty(), "shift-click did not insert the score");
        checkEq(1, countOf(inv, "fifteen_key_ensemble:score"), "the score stayed with the player");
        // 手动放不进暂存区
        check(!m.getSlot(MusicBoxMenu.STAGING_START + 1).mayPlace(guitar()), "staging slot refuses items");
        check(!be.staging().canPlaceItem(1, guitar()), "staging container refuses items");
        // Shift 点击暂存格 → 背包，取空后谱子格又收了
        m.quickMoveStack(p, MusicBoxMenu.STAGING_START);
        check(be.staging().isEmpty(), "staging emptied");
        checkEq(1, countOf(inv, "xercamusic:guitar"), "guitar went to the inventory");
        checkEq(MusicBoxBlockEntity.STATUS_NO_SCORE, m.status(), "status back to 'put in a score'");
        check(m.getSlot(0).mayPlace(next), "score slot accepts again");
        inv.clearContent();
        inv.setItem(9, next.copy());
        m.quickMoveStack(p, MusicBoxMenu.INV_START);
        check(ItemStack.matches(next, be.inventory().getItem(0)), "shift-click inserts the score now");
        helper.succeed();
    }

    /** MB18：暂存区和各声部的音量 / 开关都存档（读档一致）；默认值不写；旧存档里红色格子的乐器读档时进暂存区。 */
    @GameTest(template = TEMPLATE)
    public static void mbStagingAndMixSaved(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        MusicBoxBlockEntity fresh = new MusicBoxBlockEntity(be.getBlockPos(), be.getBlockState());
        CompoundTag defaults = fresh.saveWithoutMetadata();
        check(!defaults.contains("mixVolume") && !defaults.contains("mixOff") && !defaults.contains("Staging"),
                "defaults write no mix / staging keys: " + defaults);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        be.setPartVolume(1, 35);
        be.setPartEnabled(2, false);
        be.inventory().setItem(0, ItemStack.EMPTY); // 吉他进暂存区
        CompoundTag tag = be.saveWithoutMetadata();
        MusicBoxBlockEntity loaded = new MusicBoxBlockEntity(be.getBlockPos(), be.getBlockState());
        loaded.load(tag);
        checkEq(100, loaded.partVolume(0), "volume of part 1");
        checkEq(35, loaded.partVolume(1), "volume of part 2 saved");
        check(loaded.partEnabled(0) && loaded.partEnabled(1) && !loaded.partEnabled(2), "switches saved");
        check(loaded.staging().getItem(0).is(item("xercamusic:guitar")), "staging saved: " + loaded.staging().getItem(0));
        // 旧存档：只有 Items，原版乐谱 + 第 5 格（没有对应声部）里留着吉他
        CompoundTag old = new CompoundTag();
        ListTag items = new ListTag();
        CompoundTag sheetTag = new CompoundTag();
        writtenSheet(server, true).save(sheetTag);
        sheetTag.putByte("Slot", (byte) 0);
        items.add(sheetTag);
        CompoundTag guitarTag = new CompoundTag();
        guitar().save(guitarTag);
        guitarTag.putByte("Slot", (byte) 5);
        items.add(guitarTag);
        old.put("Items", items);
        MusicBoxBlockEntity legacy = new MusicBoxBlockEntity(be.getBlockPos(), be.getBlockState());
        legacy.load(old);
        check(legacy.inventory().getItem(5).isEmpty(), "stray instrument left slot 5");
        check(legacy.staging().getItem(0).is(item("xercamusic:guitar")), "stray instrument is in staging: " + legacy.staging().getItem(0));
        check(legacy.inventory().getItem(0).is(item("xercamusic:music_sheet")), "sheet kept");
        helper.succeed();
    }

    /**
     * MB19：声部音量 / 开关：界面路径（{@link MusicBoxMenu#applyMix}）存进方块实体、经数据槽同步回界面；开始播放时带给引擎、
     * 播放中改动立刻更新引擎（关着的声部系数为 0 = 客户端不发声）；非法值被忽略。
     */
    @GameTest(template = TEMPLATE)
    public static void mbMixSavedAndSent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(level);
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        BlockPos abs = be.getBlockPos();
        MusicBoxMenu m = menu(be, p);
        be.inventory().setItem(0, storedScore(server, 3, LONG));
        be.inventory().setItem(1, guitar());
        be.inventory().setItem(2, cello());
        be.inventory().setItem(3, violin());
        m.applyMix(1, 40, MusicBoxNetwork.KEEP); // 第 2 个声部音量 40 %
        m.applyMix(2, -1, 0);                      // 第 3 个声部关
        checkEq(40, be.partVolume(1), "volume stored in the block entity");
        check(!be.partEnabled(2), "switch stored in the block entity");
        checkEq(100, m.partVolume(1), "menu: part 1 default volume");
        checkEq(40, m.partVolume(2), "menu: part 2 volume synced through the data slots");
        check(m.partEnabled(1) && m.partEnabled(2) && !m.partEnabled(3), "menu: switches synced");
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start");
        PartMix mix = PlaybackServer.mix(level, abs);
        check(mix != null, "engine has a mix");
        check(Math.abs(mix.gain(1) - 0.4f) < 1e-6, "engine: part 2 gain 0.4, was " + mix.gain(1));
        checkEq(0f, mix.gain(2), "engine: switched-off part is silent");
        checkEq(1f, mix.gain(0), "engine: untouched part full");
        // 播放中改：立刻更新引擎，不打断播放
        m.applyMix(0, 70, MusicBoxNetwork.KEEP);
        m.applyMix(2, -1, 1);
        check(playing(level, abs), "changing the mix does not stop playback");
        mix = PlaybackServer.mix(level, abs);
        check(Math.abs(mix.gain(0) - 0.7f) < 1e-6, "live volume change: " + mix.gain(0));
        checkEq(1f, mix.gain(2), "live switch back on");
        // 非法值被忽略
        m.applyMix(MusicBoxRules.MAX_PARTS, 10, 0);
        m.applyMix(0, 101, 0);
        checkEq(70, be.partVolume(0), "out-of-range volume ignored");
        check(be.partEnabled(0), "switch of an invalid request ignored");
        be.stop();
        // 暂停后继续：新的这次播放带的是最新的混音
        m.applyMix(1, -1, 0);
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.start(), "start again");
        check(!PlaybackServer.mix(level, abs).enabled(1), "a new run starts with the current switches");
        be.stop();
        helper.succeed();
    }

    /** MB20：创造栏“总谱”里只有总谱，“十五键合奏”里有合奏音乐盒、节拍器（预置总谱来自客户端同步的列表，服务端测试里是空的）。 */
    @GameTest(template = TEMPLATE)
    public static void mbCreativeTab(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(new ResourceLocation("fifteen_key_ensemble", "scores"));
        check(tab != null, "creative tab fifteen_key_ensemble:scores is registered");
        CreativeModeTab main = BuiltInRegistries.CREATIVE_MODE_TAB.get(new ResourceLocation("fifteen_key_ensemble", "main"));
        check(main != null, "creative tab fifteen_key_ensemble:main is registered");
        // 不调 tab.buildContents：它会发 Forge 的建栏事件，在无界面服务器里把客户端专用的事件类带进来而崩；直接跑填充函数。
        List<ItemStack> shown = new ArrayList<>();
        CreativeModeTab.ItemDisplayParameters params =
                new CreativeModeTab.ItemDisplayParameters(FeatureFlags.VANILLA_SET, false, level.registryAccess());
        CreativeTabs.fillScores(params, (stack, vis) -> shown.add(stack));
        check(shown.stream().allMatch(s -> s.is(ScoreRegistry.SCORE.get())), "only scores in the scores tab");
        CreativeTabs.fillMain(params, (stack, vis) -> shown.add(stack));
        boolean blank = false, box = false, metronome = false;
        for (ItemStack s : shown) {
            blank |= s.is(ScoreRegistry.SCORE.get()) && !s.hasTag();
            box |= s.is(MusicBoxRegistry.ITEM.get());
            metronome |= s.is(MetronomeRegistry.ITEM.get());
        }
        check(blank, "blank score in the scores tab");
        check(box, "ensemble music box in the main tab");
        check(metronome, "metronome in the main tab");
        checkEq(ScoreRegistry.SCORE.get(), tab.getIconItem().getItem(), "scores tab icon is the score item");
        checkEq(MusicBoxRegistry.ITEM.get(), main.getIconItem().getItem(), "main tab icon is the music box");
        helper.succeed();
    }

    private static int countOf(net.minecraft.world.entity.player.Inventory inv, String id) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(item(id))) {
                n += inv.getItem(i).getCount();
            }
        }
        return n;
    }
}
