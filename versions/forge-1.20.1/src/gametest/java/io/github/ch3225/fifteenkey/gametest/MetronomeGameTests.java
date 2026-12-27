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
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.handplay.HandPlayTestAccess;
import io.github.ch3225.fifteenkey.metronome.MetronomeBlock;
import io.github.ch3225.fifteenkey.metronome.MetronomeBlockEntity;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.metronome.MetronomeServer;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlock;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 合奏节拍器（lane MT）的服务端自动测试。
 *
 * <p>节拍器的范围是 16 格，而同一批（batch）的测试是同时跑、彼此只隔几格放置的，所以<b>每个测试单独一批</b>
 * （{@code batch = "mt_…"}，批与批依次运行），测试结束时自己清掉放下的方块、停掉会话。
 * 手持演奏从 {@link HandPlayTestAccess} 进去，右键方块走 {@code gameMode.useItemOn}（触发右键方块事件再到方块的 use）。
 * 速度 120 bpm、4/4 时预备拍 = 一小节 2 秒 = 40 tick。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class MetronomeGameTests {
    private static final String TEMPLATE = "empty";
    private static final int Q = 480;
    /** 很长的音：120 bpm 下 40 拍 = 20 秒。 */
    private static final int LONG = Q * 40;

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

    private static Item item(String id) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        check(item != null && item != Items.AIR, "item " + id + " is not registered");
        return item;
    }

    /** 测试里放下的方块和玩家，结束时清掉。 */
    private static final class Scene {
        final GameTestHelper helper;
        final ServerLevel level;
        final List<BlockPos> blocks = new ArrayList<>();
        final List<FakePlayer> players = new ArrayList<>();

        Scene(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            clearSurroundings();
        }

        /**
         * 清掉周围 24 格内别的测试（之前的批次、上次运行留在测试世界里的）留下的合奏音乐盒和节拍器：
         * 它们在节拍器的 16 格范围内会被当成参加者。批次依次运行，所以这时别的测试都已结束。
         */
        private void clearSurroundings() {
            BlockPos c = abs(0, 1, 0);
            int r = 24;
            for (int cx = (c.getX() - r) >> 4; cx <= (c.getX() + r) >> 4; cx++) {
                for (int cz = (c.getZ() - r) >> 4; cz <= (c.getZ() + r) >> 4; cz++) {
                    var chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        continue;
                    }
                    for (var be : new ArrayList<>(chunk.getBlockEntities().values())) {
                        if (be instanceof MusicBoxBlockEntity box) {
                            box.stop();
                            box.inventory().clearContent();
                        } else if (!(be instanceof MetronomeBlockEntity)) {
                            continue;
                        }
                        PlaybackServer.stop(level, be.getBlockPos());
                        level.setBlockAndUpdate(be.getBlockPos(), Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }

        BlockPos abs(int x, int y, int z) {
            return helper.absolutePos(new BlockPos(x, y, z));
        }

        BlockPos metronome(int x, int y, int z) {
            BlockPos p = abs(x, y, z);
            level.setBlockAndUpdate(p, MetronomeRegistry.BLOCK.get().defaultBlockState());
            blocks.add(p);
            check(level.getBlockEntity(p) instanceof MetronomeBlockEntity, "metronome block entity at " + p);
            return p;
        }

        /** 合奏音乐盒；score 非 null 时放进谱子格，第 1 格放吉他。 */
        MusicBoxBlockEntity box(int x, int y, int z, ItemStack score) {
            BlockPos p = abs(x, y, z);
            level.setBlockAndUpdate(p, MusicBoxRegistry.BLOCK.get().defaultBlockState().setValue(MusicBoxBlock.FACING, Direction.NORTH));
            blocks.add(p);
            MusicBoxBlockEntity be = (MusicBoxBlockEntity) level.getBlockEntity(p);
            check(be != null, "box block entity at " + p);
            if (score != null) {
                be.inventory().setItem(0, score);
                be.inventory().setItem(1, new ItemStack(item("xercamusic:guitar")));
            }
            return be;
        }

        void block(BlockPos p, BlockState state) {
            level.setBlockAndUpdate(p, state);
            blocks.add(p);
        }

        /** 玩家站在相对坐标 (x+0.5, y, z+0.5)。 */
        FakePlayer player(double x, double y, double z) {
            FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "fke_mt"));
            moveTo(p, x, y, z);
            players.add(p);
            return p;
        }

        void moveTo(FakePlayer p, double x, double y, double z) {
            Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, y, z + 0.5));
            p.moveTo(at.x, at.y, at.z, 0, 0);
        }

        void cleanup() {
            for (FakePlayer p : players) {
                HandPlayServer.stop(p);
                PlaybackServer.stop(p);
            }
            for (int i = blocks.size() - 1; i >= 0; i--) {
                BlockPos p = blocks.get(i);
                PlaybackServer.stop(level, p);
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** 一个声部、一个长 durTicks 的音的总谱（给定速度和拍号），存进 ScoreStorage，返回带 id 的物品。 */
    static ItemStack score(MinecraftServer server, int bpm100, int num, int den, int durTicks) {
        Part part = new Part("P1", 14, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(ChordEvent.of(0, durTicks, 90, 60)))));
        UUID id = UUID.randomUUID();
        Score s = new Score(new ScoreMeta("Mt " + id, "", 1), TempoMap.constant(bpm100),
                new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den))), KeySigMap.C_MAJOR, List.of(part));
        check(ScoreStorage.get(server).save(id, s), "save score");
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, "Mt");
        tag.putInt(ScoreItem.KEY_BPS, 8);
        ListTag parts = new ListTag();
        CompoundTag p = new CompoundTag();
        p.putString(ScoreItem.PART_NAME, "P1");
        p.putInt(ScoreItem.PART_INS, 14);
        p.putInt(ScoreItem.PART_NOTES, 1);
        parts.add(p);
        tag.put(ScoreItem.KEY_PARTS, parts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    static ItemStack longScore(MinecraftServer server) {
        return score(server, 12000, 4, 4, LONG);
    }

    /** 拿着小提琴 + 总谱走手持演奏（右键入口已去掉，见 HandPlayTestAccess）：16 格内有节拍器时进入“已准备”或中途加入。 */
    private static void getReady(FakePlayer p, ItemStack score) {
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:violin")));
        p.setItemInHand(InteractionHand.OFF_HAND, score);
        HandPlayTestAccess.use(p);
    }

    /** 右键方块（真实路径：右键方块事件 → 方块的 use；手里的物品照原版规则）。 */
    private static InteractionResult clickBlock(FakePlayer p, BlockPos pos) {
        return p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static boolean runningState(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        check(s.is(MetronomeRegistry.BLOCK.get()), "metronome expected at " + pos + ", found " + s);
        return s.getValue(MetronomeBlock.RUNNING);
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

    /** MT1：方块、物品、方块实体已注册；战利品表；斧子标签；与 Music Maker 节拍器的两个 1:1 无序合成。 */
    @GameTest(template = TEMPLATE, batch = "mt_registration")
    public static void mtRegistration(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ResourceLocation id = new ResourceLocation("fifteen_key_ensemble", "metronome");
        checkEq(MetronomeRegistry.BLOCK.get(), ForgeRegistries.BLOCKS.getValue(id), "block");
        checkEq(MetronomeRegistry.ITEM.get(), ForgeRegistries.ITEMS.getValue(id), "item");
        check(ForgeRegistries.BLOCK_ENTITY_TYPES.containsKey(id), "block entity type");
        LootTable loot = server.getLootData().getLootTable(new ResourceLocation("fifteen_key_ensemble", "blocks/metronome"));
        check(loot != LootTable.EMPTY, "loot table fifteen_key_ensemble:blocks/metronome missing");
        check(MetronomeRegistry.BLOCK.get().defaultBlockState().is(BlockTags.MINEABLE_WITH_AXE), "mineable/axe tag");
        Optional<CraftingRecipe> a = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                grid(ItemStack.EMPTY, new ItemStack(item("xercamusic:metronome"))), level);
        check(a.isPresent(), "recipe xercamusic:metronome → ours");
        check(a.get().assemble(grid(new ItemStack(item("xercamusic:metronome"))), server.registryAccess())
                .is(MetronomeRegistry.ITEM.get()), "result is ours");
        Optional<CraftingRecipe> b = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                grid(new ItemStack(MetronomeRegistry.ITEM.get())), level);
        check(b.isPresent(), "recipe ours → xercamusic:metronome");
        check(b.get().assemble(grid(new ItemStack(MetronomeRegistry.ITEM.get())), server.registryAccess())
                .is(item("xercamusic:metronome")), "result is Music Maker's");
        checkEq(MetronomeServer.gate(), HandPlayServer.startGate(), "the metronome's start gate is installed");
        helper.succeed();
    }

    /**
     * MT2：准备关口：16 格内有没在运行的节拍器 → 已准备（不播放，提示）；范围外 → 立刻独奏；
     * 两台节拍器时选最近的一台。
     */
    @GameTest(template = TEMPLATE, batch = "mt_ready_gate")
    public static void mtReadyGate(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        try {
            BlockPos m = sc.metronome(2, 1, 0);
            FakePlayer p = sc.player(0, 1, 0);
            getReady(p, longScore(server));
            checkEq(HandPlayServer.State.READY, HandPlayServer.state(p), "ready near an idle metronome");
            checkEq(m, MetronomeServer.readyAt(p), "ready at the metronome");
            check(!PlaybackServer.isPlaying(p), "not playing while ready");
            checkEq(MetronomeServer.MSG_READY, MetronomeServer.lastNotice(p), "ready notice");
            check(!MetronomeServer.isRunning(sc.level, m), "metronome still idle");

            FakePlayer far = sc.player(0, 1, 20);
            getReady(far, longScore(server));
            checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(far), "out of range: solo start at once");
            checkEq(null, MetronomeServer.readyAt(far), "out of range: not ready");
            checkEq(0L, PlaybackServer.elapsedTicks(far), "solo start from the beginning");

            BlockPos m2 = sc.metronome(2, 1, 7);
            FakePlayer near2 = sc.player(0, 1, 6);
            getReady(near2, longScore(server));
            checkEq(m2, MetronomeServer.readyAt(near2), "nearest metronome wins");
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /**
     * MT3：一个玩家：已准备后真实右键节拍器 → 以 −预备拍（40 tick）开始，节拍器运行、方块状态 running；
     * 预备拍结束时玩家的进度正好到 0（与时间线相同）。
     */
    @GameTest(template = TEMPLATE, batch = "mt_one_player", timeoutTicks = 200)
    public static void mtStartOnePlayer(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        FakePlayer p = sc.player(0, 1, 2);
        getReady(p, longScore(server));
        check(clickBlock(p, m).consumesAction(), "right-click on the metronome consumed");
        check(MetronomeServer.isRunning(sc.level, m), "running after the right-click");
        checkEq(40, MetronomeServer.leadInTicks(sc.level, m), "lead-in = one 4/4 measure at 120 bpm");
        checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(p), "player session playing");
        checkEq(-40L, PlaybackServer.elapsedTicks(p), "player starts 40 ticks in the future");
        checkEq(0L, PlaybackServer.elapsedTicks(sc.level, m), "click track starts now");
        checkEq(1, MetronomeServer.participantCount(sc.level, m), "one participant");
        checkEq(null, MetronomeServer.readyAt(p), "no longer ready");
        checkEq(MetronomeServer.MSG_STARTED, MetronomeServer.lastNotice(p), "started notice to the clicker");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> check(runningState(sc.level, m), "block state running"))
                .thenWaitUntil(() -> check(PlaybackServer.elapsedTicks(p) >= 0, "count-in over"))
                .thenExecute(() -> {
                    checkEq(PlaybackServer.elapsedTicks(sc.level, m) - 40, PlaybackServer.elapsedTicks(p), "player on the timeline");
                    checkEq(MetronomeServer.timelineTicks(sc.level, m), PlaybackServer.elapsedTicks(p), "timeline");
                    check(PlaybackServer.elapsedTicks(p) <= 2, "player reached 0 when the count-in ended: " + PlaybackServer.elapsedTicks(p));
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /**
     * MT4：两个玩家拿不同的总谱（120 bpm 4/4 与 90 bpm 3/4）：预备拍按第一个准备的人（40 tick），两人进度始终相同，
     * 在同一个 tick 越过 0。
     */
    @GameTest(template = TEMPLATE, batch = "mt_two_players", timeoutTicks = 200)
    public static void mtTwoPlayersSameTick(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        FakePlayer p = sc.player(0, 1, 2);
        FakePlayer q = sc.player(3, 1, 2);
        getReady(p, longScore(server));
        getReady(q, score(server, 9000, 3, 4, LONG));
        checkEq(m, MetronomeServer.readyAt(q), "second player ready");
        MetronomeServer.toggle(sc.level, m, null);
        checkEq(40, MetronomeServer.leadInTicks(sc.level, m), "lead score = first ready player's");
        checkEq(2, MetronomeServer.participantCount(sc.level, m), "two participants");
        checkEq(-40L, PlaybackServer.elapsedTicks(p), "p in the future");
        checkEq(-40L, PlaybackServer.elapsedTicks(q), "q in the future");
        long[] seen = {Long.MIN_VALUE};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    checkEq(PlaybackServer.elapsedTicks(p), PlaybackServer.elapsedTicks(q), "same progress every tick");
                    seen[0] = PlaybackServer.elapsedTicks(p);
                    check(seen[0] >= 0, "count-in over");
                })
                .thenExecute(() -> {
                    checkEq(PlaybackServer.elapsedTicks(p), PlaybackServer.elapsedTicks(q), "started on the same tick");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /**
     * MT5：音乐盒：范围内有内容的一起开始（没人准备时领奏 = 它的总谱：100 bpm 3/4 → 36 tick 预备拍），
     * 范围外的不开始，已在播放的不动（同一次播放，不重开）。
     */
    @GameTest(template = TEMPLATE, batch = "mt_boxes")
    public static void mtBoxes(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        try {
            BlockPos m = sc.metronome(1, 1, 0);
            MusicBoxBlockEntity in = sc.box(3, 1, 0, score(server, 10000, 3, 4, LONG));
            MusicBoxBlockEntity out = sc.box(1, 1, 20, longScore(server));
            MusicBoxBlockEntity busy = sc.box(1, 1, 3, longScore(server));
            MusicBoxBlockEntity empty = sc.box(0, 1, 3, null);
            checkEq(MusicBoxBlockEntity.StartResult.STARTED, busy.start(), "busy box playing on its own");
            long busySerial = PlaybackServer.serial(sc.level, busy.getBlockPos());
            MetronomeServer.toggle(sc.level, m, null);
            check(MetronomeServer.isRunning(sc.level, m), "running");
            checkEq(36, MetronomeServer.leadInTicks(sc.level, m), "lead = the box's score (100 bpm 3/4)");
            checkEq(1, MetronomeServer.participantCount(sc.level, m), "only the box in range");
            check(in.isPlaying(), "box in range plays");
            checkEq(-36L, PlaybackServer.elapsedTicks(sc.level, in.getBlockPos()), "box starts after the count-in");
            check(sc.level.getBlockState(in.getBlockPos()).getValue(MusicBoxBlock.PLAYING), "box shows playing");
            check(!out.isPlaying(), "box out of range left alone");
            checkEq(busySerial, PlaybackServer.serial(sc.level, busy.getBlockPos()), "already playing box not restarted");
            check(!empty.isPlaying(), "empty box not started");
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /** MT6：附近没人准备、没有能播放的盒子 → 什么都不开始，只提示点击者。 */
    @GameTest(template = TEMPLATE, batch = "mt_nobody")
    public static void mtNobody(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        try {
            BlockPos m = sc.metronome(1, 1, 0);
            sc.box(3, 1, 0, null);
            FakePlayer p = sc.player(0, 1, 2);
            check(clickBlock(p, m).consumesAction(), "right-click consumed");
            check(!MetronomeServer.isRunning(sc.level, m), "not running");
            check(!PlaybackServer.isPlaying(sc.level, m), "no click track");
            checkEq(MetronomeServer.MSG_NOBODY, MetronomeServer.lastNotice(p), "nobody notice");
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /**
     * MT7：中途加入：运行中的节拍器旁准备好的玩家立刻开始，进度 = 时间线：预备拍中加入的为负（与音乐盒同时起奏），
     * 之后加入的为正（从当前位置接着进来）。
     */
    @GameTest(template = TEMPLATE, batch = "mt_late_join", timeoutTicks = 200)
    public static void mtLateJoin(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        MusicBoxBlockEntity box = sc.box(3, 1, 0, longScore(server));
        BlockPos bp = box.getBlockPos();
        MetronomeServer.toggle(sc.level, m, null);
        FakePlayer early = sc.player(0, 1, 2);
        FakePlayer late = sc.player(2, 1, 2);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    getReady(early, longScore(server));
                    checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(early), "joins at once (no ready state)");
                    long t = PlaybackServer.elapsedTicks(sc.level, bp);
                    check(t < 0, "still in the count-in: " + t);
                    checkEq(t, PlaybackServer.elapsedTicks(early), "joins with everyone (negative progress)");
                })
                .thenIdle(50)
                .thenExecute(() -> {
                    getReady(late, longScore(server));
                    long t = PlaybackServer.elapsedTicks(sc.level, bp);
                    check(t > 0, "piece already running: " + t);
                    checkEq(t, PlaybackServer.elapsedTicks(late), "late player comes in at the current position");
                    checkEq(MetronomeServer.timelineTicks(sc.level, m), t, "timeline");
                    checkEq(3, MetronomeServer.participantCount(sc.level, m), "three participants");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /** MT8：再右键（停止）：它启动的全部停止，拍子轨停止，节拍器复位。 */
    @GameTest(template = TEMPLATE, batch = "mt_stop_all")
    public static void mtStopAll(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        try {
            BlockPos m = sc.metronome(1, 1, 0);
            MusicBoxBlockEntity box = sc.box(3, 1, 0, longScore(server));
            FakePlayer p = sc.player(0, 1, 2);
            getReady(p, longScore(server));
            MetronomeServer.toggle(sc.level, m, p);
            checkEq(2, MetronomeServer.participantCount(sc.level, m), "player + box");
            MetronomeServer.toggle(sc.level, m, p);
            check(!MetronomeServer.isRunning(sc.level, m), "metronome idle");
            check(!PlaybackServer.isPlaying(sc.level, m), "click track stopped");
            checkEq(null, HandPlayServer.state(p), "player stopped");
            check(!PlaybackServer.isPlaying(p), "player's playback stopped");
            check(!box.isPlaying(), "box stopped");
            checkEq(MetronomeServer.MSG_STOPPED, MetronomeServer.lastNotice(p), "stopped notice");
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /** MT9：一个参加者自己停（玩家再右键）→ 其余照常；最后一个也停了 → 节拍器自己复位。 */
    @GameTest(template = TEMPLATE, batch = "mt_one_stops")
    public static void mtOneStops(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        MusicBoxBlockEntity box = sc.box(3, 1, 0, longScore(server));
        FakePlayer p = sc.player(0, 1, 2);
        getReady(p, longScore(server));
        MetronomeServer.toggle(sc.level, m, null);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    HandPlayTestAccess.use(p); // 再右键 = 停
                    checkEq(null, HandPlayServer.state(p), "player stopped on their own");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(box.isPlaying(), "box still playing");
                    check(MetronomeServer.isRunning(sc.level, m), "metronome still running");
                    checkEq(1, MetronomeServer.participantCount(sc.level, m), "one participant left");
                    box.stop();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(!MetronomeServer.isRunning(sc.level, m), "all stopped individually → reset");
                    check(!PlaybackServer.isPlaying(sc.level, m), "click track stopped");
                    check(!runningState(sc.level, m), "block state idle");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /** MT10：全部自然播完（只写了一两拍的谱子，播到小节末尾 = 2 秒）→ 节拍器自己复位；播完之前（预备拍 + 曲子期间）一直在运行。 */
    @GameTest(template = TEMPLATE, batch = "mt_auto_reset", timeoutTicks = 200)
    public static void mtAutoReset(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        MusicBoxBlockEntity box = sc.box(3, 1, 0, score(server, 12000, 4, 4, 2 * Q));
        FakePlayer p = sc.player(0, 1, 2);
        getReady(p, score(server, 12000, 4, 4, Q));
        MetronomeServer.toggle(sc.level, m, null);
        checkEq(40L, PlaybackServer.durationTicks(sc.level, box.getBlockPos()), "box piece = one measure, 2 s");
        helper.startSequence()
                .thenIdle(45)
                .thenExecute(() -> {
                    check(MetronomeServer.isRunning(sc.level, m), "running during the piece");
                    check(box.isPlaying(), "box playing");
                    check(runningState(sc.level, m), "block state running");
                })
                .thenWaitUntil(() -> check(!MetronomeServer.isRunning(sc.level, m), "reset by itself"))
                .thenExecute(() -> {
                    check(!box.isPlaying(), "box finished");
                    checkEq(null, HandPlayServer.state(p), "player finished");
                    check(!PlaybackServer.isPlaying(sc.level, m), "click track gone");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    check(!runningState(sc.level, m), "block state idle");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /** MT11：红石：上升沿开始，下降沿不管，再一个上升沿停止。 */
    @GameTest(template = TEMPLATE, batch = "mt_redstone")
    public static void mtRedstone(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        MusicBoxBlockEntity box = sc.box(3, 1, 0, longScore(server));
        BlockPos power = m.above();
        helper.startSequence()
                .thenExecute(() -> sc.block(power, Blocks.REDSTONE_BLOCK.defaultBlockState()))
                .thenIdle(2)
                .thenExecute(() -> {
                    check(MetronomeServer.isRunning(sc.level, m), "rising edge starts");
                    check(box.isPlaying(), "box started");
                    sc.level.setBlockAndUpdate(power, Blocks.AIR.defaultBlockState());
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(MetronomeServer.isRunning(sc.level, m), "falling edge does nothing");
                    sc.level.setBlockAndUpdate(power, Blocks.REDSTONE_BLOCK.defaultBlockState());
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(!MetronomeServer.isRunning(sc.level, m), "second rising edge stops");
                    check(!box.isPlaying(), "box stopped");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /**
     * MT12：潜行右键切换“演奏中也打拍子”（空手、拿着乐器都行；拿着方块时照原版放方块，不切换）；
     * 运行中切换时拍子轨从当前进度接着播（新的一次播放、进度不变）。
     */
    @GameTest(template = TEMPLATE, batch = "mt_sneak_clicks")
    public static void mtSneakClicks(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        try {
            BlockPos m = sc.metronome(1, 1, 0);
            MetronomeBlockEntity be = (MetronomeBlockEntity) sc.level.getBlockEntity(m);
            FakePlayer p = sc.player(0, 1, 2);
            p.setShiftKeyDown(true);
            check(!be.clicksDuringPiece(), "off by default");
            clickBlock(p, m);
            check(be.clicksDuringPiece(), "sneak + right-click (empty hands) turns it on");
            checkEq(MetronomeServer.MSG_CLICKS_ON, MetronomeServer.lastNotice(p), "on notice");
            check(!MetronomeServer.isRunning(sc.level, m), "sneak-click does not start");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:violin")));
            clickBlock(p, m);
            check(!be.clicksDuringPiece(), "sneak + right-click with an instrument turns it off");
            checkEq(MetronomeServer.MSG_CLICKS_OFF, MetronomeServer.lastNotice(p), "off notice");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS));
            clickBlock(p, m);
            check(!be.clicksDuringPiece(), "holding a block: places it instead");
            if (sc.level.getBlockState(m.above()).is(Blocks.OAK_PLANKS)) {
                sc.blocks.add(m.above());
            }
            // 运行中切换
            sc.box(3, 1, 0, longScore(server));
            MetronomeServer.toggle(sc.level, m, null);
            long serial = PlaybackServer.serial(sc.level, m);
            long at = PlaybackServer.elapsedTicks(sc.level, m);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            clickBlock(p, m);
            check(be.clicksDuringPiece(), "on while running");
            check(MetronomeServer.isRunning(sc.level, m), "still running");
            check(PlaybackServer.serial(sc.level, m) != serial, "click track replaced");
            checkEq(at, PlaybackServer.elapsedTicks(sc.level, m), "click track continues at the same position");
            p.setShiftKeyDown(false);
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /** MT13：破坏节拍器：它的合奏停止；选了另一台（被破坏的）节拍器的已准备玩家取消准备。 */
    @GameTest(template = TEMPLATE, batch = "mt_break")
    public static void mtBreakStops(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        try {
            BlockPos m = sc.metronome(1, 1, 0);
            MusicBoxBlockEntity box = sc.box(3, 1, 0, longScore(server));
            MetronomeServer.toggle(sc.level, m, null);
            check(box.isPlaying(), "box playing");
            sc.level.destroyBlock(m, false);
            check(!box.isPlaying(), "breaking the metronome stops its ensemble");
            check(!MetronomeServer.isRunning(sc.level, m), "no ensemble");
            check(!PlaybackServer.isPlaying(sc.level, m), "click track stopped");

            BlockPos m2 = sc.metronome(1, 1, 0);
            FakePlayer p = sc.player(0, 1, 2);
            getReady(p, longScore(server));
            checkEq(m2, MetronomeServer.readyAt(p), "ready");
            sc.level.destroyBlock(m2, false);
            checkEq(null, HandPlayServer.state(p), "ready state cleared");
            checkEq(null, MetronomeServer.readyAt(p), "metronome forgot the player");
            checkEq(MetronomeServer.MSG_CLEARED, MetronomeServer.lastNotice(p), "cleared notice");
        } finally {
            sc.cleanup();
        }
        helper.succeed();
    }

    /** MT14：已准备的玩家走出范围 → 取消准备并提示；换了手里的物品 → 手持演奏取消，节拍器也忘掉他。 */
    @GameTest(template = TEMPLATE, batch = "mt_ready_lost")
    public static void mtReadyLost(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        FakePlayer p = sc.player(0, 1, 2);
        FakePlayer q = sc.player(2, 1, 2);
        getReady(p, longScore(server));
        getReady(q, longScore(server));
        checkEq(m, MetronomeServer.readyAt(p), "p ready");
        checkEq(m, MetronomeServer.readyAt(q), "q ready");
        sc.moveTo(p, 0, 1, 20);
        q.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    checkEq(null, HandPlayServer.state(p), "left the range: no longer ready");
                    checkEq(null, MetronomeServer.readyAt(p), "metronome forgot p");
                    checkEq(MetronomeServer.MSG_READY_LOST, MetronomeServer.lastNotice(p), "ready-lost notice");
                    checkEq(null, HandPlayServer.state(q), "switched item: hand-play cancelled");
                    checkEq(null, MetronomeServer.readyAt(q), "metronome forgot q");
                    // 没人准备了：右键只提示
                    MetronomeServer.toggle(sc.level, m, q);
                    check(!MetronomeServer.isRunning(sc.level, m), "nobody left to start");
                    sc.cleanup();
                })
                .thenSucceed();
    }

    /**
     * MT-P（决策 #12）：节拍器开始的合奏里，盒子的循环开关不起作用（之后切换也不影响这次播放）；在盒子界面里暂停 =
     * 离开这场合奏；全部都离开后节拍器复位；暂停的盒子再播放是单独的一次播放，这时才按循环开关循环。
     */
    @GameTest(template = TEMPLATE, batch = "mt_box_pause", timeoutTicks = 200)
    public static void mtBoxPauseLeaves(GameTestHelper helper) {
        Scene sc = new Scene(helper);
        MinecraftServer server = sc.level.getServer();
        BlockPos m = sc.metronome(1, 1, 0);
        MusicBoxBlockEntity a = sc.box(3, 1, 0, longScore(server));
        MusicBoxBlockEntity b = sc.box(3, 1, 2, longScore(server));
        a.setLoop(true);
        MetronomeServer.toggle(sc.level, m, null);
        check(MetronomeServer.isRunning(sc.level, m), "running");
        checkEq(2, MetronomeServer.participantCount(sc.level, m), "two boxes in the ensemble");
        check(!PlaybackServer.isLooping(sc.level, a.getBlockPos()), "loop flag ignored for the ensemble run");
        a.setLoop(false);
        a.setLoop(true);
        check(!PlaybackServer.isLooping(sc.level, a.getBlockPos()), "toggling the loop does not affect the ensemble run");
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    a.pause();
                    check(a.pausedTicks() >= 0, "paused position kept");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    checkEq(1, MetronomeServer.participantCount(sc.level, m), "the paused box left the ensemble");
                    check(MetronomeServer.isRunning(sc.level, m), "metronome keeps running for the other box");
                    check(b.isPlaying(), "other box still plays");
                    b.pause();
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(!MetronomeServer.isRunning(sc.level, m), "everyone left → metronome resets");
                    a.play();
                    check(a.isPlaying(), "paused box plays again on its own");
                    check(PlaybackServer.isLooping(sc.level, a.getBlockPos()), "standalone run uses the loop flag");
                    a.stop();
                    b.stop();
                    sc.cleanup();
                })
                .thenSucceed();
    }
}
