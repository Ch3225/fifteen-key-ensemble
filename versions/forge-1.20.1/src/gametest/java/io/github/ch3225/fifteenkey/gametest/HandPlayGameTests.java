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
import io.github.ch3225.fifteenkey.handplay.HandPlayNetwork;
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.handplay.HandPlayTestAccess;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.entity.EntityMusicSpirit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 手持演奏（lane HH）的服务端自动测试：右键不再拦、手里总谱的给谱规则；保留的服务端代码：单声部 / 多声部开始、乐器数组、再右键停止、各种停止条件、
 * 自然播完、开始关口（给节拍器）、实体声源的引擎 API。
 *
 * <p>真实右键走 {@code FakePlayer.gameMode.useItem}；手持演奏的流程从 {@link HandPlayTestAccess} 进去（右键入口已去掉）。
 * 乐器编号：吉他 0、小提琴 9、大提琴 10、钢琴 14。每个测试自己的 FakePlayer 和总谱（随机 id）。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class HandPlayGameTests {
    private static final String TEMPLATE = "empty";
    /** 很长的音：120 bpm 下 40 拍 = 20 秒。 */
    private static final int LONG = 480 * 40;
    private static final int VIOLIN = 9;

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

    private static FakePlayer player(GameTestHelper helper) {
        FakePlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "fke_hand"));
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 1, 0.5));
        p.moveTo(at.x, at.y, at.z, 0, 0);
        return p;
    }

    /** n 个声部（默认乐器依次 钢琴、大提琴、小提琴…），每个声部一个音（长 durTicks），存进 ScoreStorage，返回带 id 的物品。 */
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
        Score score = new Score(new ScoreMeta("Hand " + id, "", 1), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, parts);
        check(ScoreStorage.get(server).save(id, score), "save score");
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, "Hand");
        tag.putInt(ScoreItem.KEY_BPS, 8);
        tag.put(ScoreItem.KEY_PARTS, itemParts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    private static UUID idOf(ItemStack score) {
        return score.getTag().getUUID(ScoreItem.KEY_ID);
    }

    /** 已写的 Music Maker 乐谱（数据写进 MusicManager）。 */
    private static ItemStack writtenSheet(MinecraftServer server) {
        UUID id = UUID.randomUUID();
        List<NoteEvent> events = List.of(new NoteEvent((byte) 60, (short) 0, (byte) 80, (byte) 8));
        MusicManager.setMusicData(id, 1, new ArrayList<>(events), server);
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

    private static void hold(FakePlayer p, ItemStack main, ItemStack off) {
        p.setItemInHand(InteractionHand.MAIN_HAND, main);
        p.setItemInHand(InteractionHand.OFF_HAND, off);
    }

    /** 真实的右键路径（服务端 ServerPlayerGameMode.useItem，会触发 RightClickItem 事件）。 */
    private static InteractionResult use(FakePlayer p, InteractionHand hand) {
        return p.gameMode.useItem(p, p.level(), p.getItemInHand(hand), hand);
    }

    private static void discardSpirits(FakePlayer p) {
        for (Entity e : p.level().getEntitiesOfClass(EntityMusicSpirit.class, new AABB(p.blockPosition()).inflate(8))) {
            e.discard();
        }
    }

    private static void cleanup(FakePlayer p) {
        HandPlayServer.stop(p);
        PlaybackServer.stop(p);
    }

    // ======================= 测试 =======================

    /**
     * HH1：右键不再拦（决策 #15）。主手乐器 + 副手总谱 → 走 Music Maker 自己的 use（客户端打开乐器界面），服务端
     * 什么都不开始；右键放在世界里的钢琴方块同样；副手是 Music Maker 乐谱时它自己的自动演奏照常（出现音乐精灵）。
     */
    @GameTest(template = TEMPLATE)
    public static void hhRightClickNotIntercepted(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ItemStack score3 = storedScore(server, 3, LONG);
        for (String instrument : new String[]{"xercamusic:violin", "xercamusic:piano"}) {
            FakePlayer p = player(helper);
            hold(p, new ItemStack(item(instrument)), score3.copy());
            check(use(p, InteractionHand.MAIN_HAND).consumesAction(), instrument + ": main hand use consumes (off hand never runs)");
            checkNothingOfOurs(p, instrument);
        }
        // 放在世界里的钢琴：方块自己打开界面
        FakePlayer q = player(helper);
        hold(q, new ItemStack(item("xercamusic:violin")), score3.copy());
        BlockPos piano = helper.absolutePos(new BlockPos(0, 1, 1));
        level.setBlockAndUpdate(piano, ForgeRegistries.BLOCKS.getValue(new ResourceLocation("xercamusic:piano")).defaultBlockState());
        InteractionResult r = q.gameMode.useItemOn(q, level, q.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(piano), Direction.UP, piano, false));
        check(r.consumesAction(), "piano block consumes the click: " + r);
        checkNothingOfOurs(q, "piano block");
        level.setBlockAndUpdate(piano, Blocks.AIR.defaultBlockState());

        // 乐器 + Music Maker 乐谱：Music Maker 自己处理（服务端生成音乐精灵）
        FakePlayer s = player(helper);
        hold(s, new ItemStack(item("xercamusic:violin")), writtenSheet(server));
        use(s, InteractionHand.MAIN_HAND);
        check(!s.level().getEntitiesOfClass(EntityMusicSpirit.class, new AABB(s.blockPosition()).inflate(8)).isEmpty(),
                "Music Maker's own auto-play ran (music spirit spawned)");
        discardSpirits(s);
        helper.succeed();
    }

    private static void checkNothingOfOurs(FakePlayer p, String what) {
        check(HandPlayServer.pendingChoice(p) == null && HandPlayServer.state(p) == null, what + ": no hand-play");
        check(!PlaybackServer.isPlaying(p), what + ": nothing plays");
        check(p.level().getEntitiesOfClass(EntityMusicSpirit.class, new AABB(p.blockPosition()).inflate(8)).isEmpty(),
                what + ": no Music Maker auto-play");
    }

    /**
     * HH8：给谱：拿在手里（主手或副手）的总谱给自己；版本不对、没拿着、别人拿着的都不给（没在播放时）。
     */
    @GameTest(template = TEMPLATE)
    public static void hhServeHeldScore(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ItemStack score = storedScore(server, 2, LONG);
        UUID id = idOf(score);
        FakePlayer p = player(helper);
        FakePlayer other = player(helper);
        hold(p, ItemStack.EMPTY, ItemStack.EMPTY);
        check(PlaybackServer.findServable(p, id, 1) == null, "not held, not playing: refused");
        hold(p, ItemStack.EMPTY, score.copy());
        check(PlaybackServer.findServable(p, id, 1) != null, "held in the off hand: served");
        check(PlaybackServer.findServable(p, id, 2) == null, "wrong version: refused");
        check(PlaybackServer.findServable(other, id, 1) == null, "someone else holds it: refused");
        check(PlaybackServer.findServable(id, 1) == null, "general rule unchanged");
        hold(p, score.copy(), ItemStack.EMPTY);
        check(PlaybackServer.findServable(p, id, 1) != null, "held in the main hand: served");
        hold(p, ItemStack.EMPTY, ItemStack.EMPTY);
        check(PlaybackServer.findServable(p, id, 1) == null, "put away: refused again");
        helper.succeed();
    }

    /** HH2：单声部总谱：右键直接开始（不弹选声部），乐器 = 手里的；再右键停止。 */
    @GameTest(template = TEMPLATE)
    public static void hhSinglePart(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        FakePlayer p = player(helper);
        hold(p, new ItemStack(item("xercamusic:guitar")), storedScore(server, 1, LONG));
        HandPlayTestAccess.use(p);
        checkEq(null, HandPlayServer.pendingChoice(p), "no chooser for a single part");
        checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(p), "playing at once");
        check(PlaybackServer.isPlaying(p), "engine plays on the player");
        checkEq("[0]", Arrays.toString(PlaybackServer.instruments(p)), "instrument = held guitar, not the part's piano");
        checkEq(HandPlayServer.MSG_STARTED, HandPlayServer.lastNotice(p), "started notice");
        HandPlayTestAccess.use(p);
        checkEq(null, HandPlayServer.state(p), "right-click again stops");
        check(!PlaybackServer.isPlaying(p), "engine stopped");
        checkEq(HandPlayServer.MSG_STOPPED, HandPlayServer.lastNotice(p), "stopped notice");
        helper.succeed();
    }

    /**
     * HH3：多声部：右键 → 发声部表（名字、编辑器里的乐器、手里的乐器）→ 选第 2 个 → 开始，乐器数组只有第 2 个声部有、
     * 是手里的小提琴；对不上的选择（版本 / 序号 / 换了乐器）被忽略。
     */
    @GameTest(template = TEMPLATE)
    public static void hhMultiPartChoose(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        FakePlayer p = player(helper);
        ItemStack score = storedScore(server, 3, LONG);
        UUID id = idOf(score);
        hold(p, new ItemStack(item("xercamusic:violin")), score);
        HandPlayTestAccess.use(p);
        HandPlayNetwork.PartList list = HandPlayServer.pendingChoice(p);
        check(list != null, "chooser requested");
        checkEq(id, list.scoreId(), "list score id");
        checkEq(1, list.version(), "list version");
        checkEq(VIOLIN, list.heldInstrument(), "held instrument");
        checkEq("[PartRow[name=P1, instrument=14], PartRow[name=P2, instrument=10], PartRow[name=P3, instrument=9]]",
                list.parts().toString(), "rows");
        checkEq(null, HandPlayServer.state(p), "nothing starts before the choice");
        HandPlayServer.onPartChosen(p, id, 2, 1);
        checkEq(null, HandPlayServer.state(p), "wrong version ignored");
        HandPlayServer.onPartChosen(p, id, 1, 3);
        checkEq(null, HandPlayServer.state(p), "part out of range ignored");
        HandPlayServer.onPartChosen(p, UUID.randomUUID(), 1, 1);
        checkEq(null, HandPlayServer.state(p), "other score ignored");
        HandPlayServer.onPartChosen(p, id, 1, 1);
        checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(p), "started on choice");
        checkEq("[-1, 9]", Arrays.toString(PlaybackServer.instruments(p)), "only part 2, with the held violin");
        checkEq(1, HandPlayServer.request(p).part(), "request part");
        checkEq("P2", HandPlayServer.request(p).partName(), "request part name");
        checkEq(null, HandPlayServer.pendingChoice(p), "pending cleared");
        HandPlayTestAccess.use(p);
        checkEq(null, HandPlayServer.state(p), "right-click again stops");

        // 弹出窗口后换了乐器再选：忽略
        FakePlayer q = player(helper);
        hold(q, new ItemStack(item("xercamusic:violin")), score.copy());
        HandPlayTestAccess.use(q);
        check(HandPlayServer.pendingChoice(q) != null, "chooser for q");
        q.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:cello")));
        HandPlayServer.onPartChosen(q, id, 1, 0);
        checkEq(null, HandPlayServer.state(q), "choice after switching the instrument ignored");
        helper.succeed();
    }

    /** 每个停止条件一个玩家：开始后改变条件，下一 tick 会话没了、引擎也停了。 */
    private interface Breaker {
        void apply(FakePlayer p, ServerLevel level);
    }

    /**
     * HH4：停止条件：主手换成别的乐器 / 空手、副手拿走 / 换成另一份总谱、死亡、被移除、换维度、下线；
     * 主手换成同一种乐器的另一件不停。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void hhStopConditions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        String[] names = {"main hand other instrument", "main hand empty", "off hand empty", "off hand other score",
                "dead", "removed", "changed dimension", "logged out"};
        Breaker[] breakers = {
                (p, l) -> p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:cello"))),
                (p, l) -> p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY),
                (p, l) -> p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY),
                (p, l) -> p.setItemInHand(InteractionHand.OFF_HAND, storedScore(server, 1, LONG)),
                (p, l) -> p.setHealth(0),
                (p, l) -> p.discard(),
                (p, l) -> p.setServerLevel(server.getLevel(Level.NETHER)),
                (p, l) -> MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(p)),
        };
        FakePlayer[] players = new FakePlayer[breakers.length];
        UUID[] ids = new UUID[breakers.length];
        for (int i = 0; i < breakers.length; i++) {
            players[i] = player(helper);
            ItemStack score = storedScore(server, 1, LONG);
            ids[i] = idOf(score);
            hold(players[i], new ItemStack(item("xercamusic:violin")), score);
            HandPlayTestAccess.use(players[i]);
            checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(players[i]), names[i] + ": started");
        }
        // 同一种乐器换一件：继续
        FakePlayer keep = player(helper);
        hold(keep, new ItemStack(item("xercamusic:violin")), storedScore(server, 1, LONG));
        HandPlayTestAccess.use(keep);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    for (int i = 0; i < breakers.length; i++) {
                        check(HandPlayServer.state(players[i]) == HandPlayServer.State.PLAYING, names[i] + ": still playing before the change");
                        breakers[i].apply(players[i], level);
                    }
                    keep.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("xercamusic:violin")));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    for (int i = 0; i < breakers.length; i++) {
                        checkEq(null, HandPlayServer.state(players[i]), names[i] + ": session ended");
                        check(PlaybackServer.findServable(ids[i], 1) == null, names[i] + ": engine playback gone");
                    }
                    checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(keep), "same instrument kind keeps playing");
                    cleanup(keep);
                    players[6].setServerLevel(level);
                })
                .thenSucceed();
    }

    /** HH5：自然播完清掉会话并提示“演奏结束”。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void hhNaturalEnd(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        FakePlayer p = player(helper);
        hold(p, new ItemStack(item("xercamusic:violin")), storedScore(server, 1, 240)); // 一个八分音符，播到小节末尾 = 40 tick
        HandPlayTestAccess.use(p);
        checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(p), "started");
        helper.startSequence()
                .thenWaitUntil(() -> check(HandPlayServer.state(p) == null, "still playing"))
                .thenExecute(() -> {
                    check(!PlaybackServer.isPlaying(p), "engine done");
                    checkEq(HandPlayServer.MSG_FINISHED, HandPlayServer.lastNotice(p), "finished notice");
                })
                .thenSucceed();
    }

    /**
     * HH6：开始关口（节拍器的挂钩）：接管时进入 READY、不播放；再右键取消（通知关口）；
     * {@link HandPlayServer#startReady} 放行后按同样的乐器数组开始。只接管本测试的玩家。
     */
    @GameTest(template = TEMPLATE)
    public static void hhStartGate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        FakePlayer p = player(helper);
        AtomicInteger deferred = new AtomicInteger();
        AtomicInteger cancelled = new AtomicInteger();
        // 平时装着的是节拍器的关口（MetronomeServer）；测试完装回去
        HandPlayServer.StartGate previous = HandPlayServer.startGate();
        HandPlayServer.setStartGate(new HandPlayServer.StartGate() {
            @Override
            public boolean defer(HandPlayServer.Request request) {
                if (request.player() != p) {
                    return false;
                }
                deferred.incrementAndGet();
                return true;
            }

            @Override
            public void cancelled(HandPlayServer.Request request) {
                if (request.player() == p) {
                    cancelled.incrementAndGet();
                }
            }
        });
        try {
            ItemStack score = storedScore(server, 3, LONG);
            hold(p, new ItemStack(item("xercamusic:violin")), score);
            HandPlayTestAccess.use(p);
            HandPlayServer.onPartChosen(p, idOf(score), 1, 2);
            checkEq(1, deferred.get(), "gate asked once");
            checkEq(HandPlayServer.State.READY, HandPlayServer.state(p), "ready");
            check(!PlaybackServer.isPlaying(p), "not playing while ready");
            HandPlayTestAccess.use(p);
            checkEq(null, HandPlayServer.state(p), "right-click cancels ready");
            checkEq(1, cancelled.get(), "gate told about the cancel");
            HandPlayTestAccess.use(p);
            HandPlayServer.onPartChosen(p, idOf(score), 1, 2);
            checkEq(HandPlayServer.State.READY, HandPlayServer.state(p), "ready again");
            check(HandPlayServer.startReady(p), "startReady");
            checkEq(HandPlayServer.State.PLAYING, HandPlayServer.state(p), "playing after release");
            checkEq("[-1, -1, 9]", Arrays.toString(PlaybackServer.instruments(p)), "instrument array");
            check(!HandPlayServer.startReady(p), "startReady only from READY");
            cleanup(p);
        } finally {
            HandPlayServer.setStartGate(previous);
        }
        helper.succeed();
    }

    /**
     * HH7：实体声源的引擎 API：开始 / 是否在播放 / 进度 / 给谱（播放中给、停止后不给）/ 停止；
     * 同一份总谱同时在方块上播放互不影响（方块规则不变）；实体被移除后下一 tick 丢掉；找不到总谱时不开始。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void hhEntityEngine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = player(helper);
        ItemStack score = storedScore(server, 2, LONG);
        UUID id = idOf(score);
        BlockPos block = helper.absolutePos(new BlockPos(1, 1, 1));
        check(!PlaybackServer.start(p, UUID.randomUUID(), new int[]{0}, null), "unknown score does not start");
        check(PlaybackServer.findServable(id, 1) == null, "stored but not playing: not served");
        check(PlaybackServer.start(p, id, new int[]{-1, 9}, null), "entity start");
        check(PlaybackServer.isPlaying(p), "entity playing");
        check(PlaybackServer.findServable(id, 1) != null, "served while the entity plays");
        check(PlaybackServer.start(level, block, id, new int[]{0, 10}, null), "block start");
        long[] before = {0};
        helper.startSequence()
                .thenExecute(() -> before[0] = PlaybackServer.elapsedTicks(p))
                .thenIdle(3)
                .thenExecute(() -> {
                    check(PlaybackServer.elapsedTicks(p) >= before[0] + 3, "entity elapsed advances: " + PlaybackServer.elapsedTicks(p));
                    check(PlaybackServer.stop(p), "entity stop");
                    check(!PlaybackServer.isPlaying(p), "entity stopped");
                    check(PlaybackServer.isPlaying(level, block), "block unaffected");
                    check(PlaybackServer.findServable(id, 1) != null, "still served by the block");
                    PlaybackServer.stop(level, block);
                    check(PlaybackServer.findServable(id, 1) == null, "not served after both stopped");
                    check(PlaybackServer.start(p, id, new int[]{9}, null), "restart");
                    p.discard();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(!PlaybackServer.isPlaying(p), "dropped after the entity was removed");
                    check(PlaybackServer.findServable(id, 1) == null, "no longer served");
                })
                .thenSucceed();
    }
}
