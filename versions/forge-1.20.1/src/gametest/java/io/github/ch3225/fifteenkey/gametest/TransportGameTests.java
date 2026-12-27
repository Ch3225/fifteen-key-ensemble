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
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlock;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxMenu;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

/**
 * 合奏音乐盒的播放控制（播放 / 暂停 / 停止 / 单曲循环，决策 #12）的服务端自动测试。
 *
 * <p>测试用的总谱：一个声部、一个长音，120 bpm（一拍 = 10 tick）。{@link #LONG} 约 20 秒；{@link #SHORT} = 5 tick
 * （用 1/8 拍号，正好写满一小节，循环重开发生在 5 tick 的整数倍上；它从头开始的空小节也只有 5 tick）。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class TransportGameTests {
    private static final String TEMPLATE = "empty";
    private static final int LONG = 480 * 40;
    private static final int SHORT = 240;
    /** 从头开始前面的两个空小节（决策 #66；120 bpm、4/4，一小节 40 tick）。 */
    private static final int LEAD = 80;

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

    /** 一个声部、一个长 durTicks 个 PPQ tick 的音（120 bpm）的总谱，存进 ScoreStorage，返回带 id 的物品。 */
    private static ItemStack score(MinecraftServer server, int durTicks) {
        Part part = new Part("P1", 0, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, durTicks, 90, 60)))));
        UUID id = UUID.randomUUID();
        TimeSigMap sigs = durTicks == SHORT
                ? new TimeSigMap(List.of(new TimeSigMap.Change(0, 1, 8))) : TimeSigMap.COMMON;
        Score s = new Score(new ScoreMeta("Tp " + id, "", 1), TempoMap.constant(12000), sigs,
                KeySigMap.C_MAJOR, List.of(part));
        check(ScoreStorage.get(server).save(id, s), "save score");
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, "Tp");
        tag.putInt(ScoreItem.KEY_BPS, 8);
        ListTag parts = new ListTag();
        CompoundTag p = new CompoundTag();
        p.putString(ScoreItem.PART_NAME, "P1");
        p.putInt(ScoreItem.PART_INS, 0);
        p.putInt(ScoreItem.PART_NOTES, 1);
        parts.add(p);
        tag.put(ScoreItem.KEY_PARTS, parts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    private static MusicBoxBlockEntity box(GameTestHelper helper, ItemStack score) {
        helper.setBlock(BlockPos.ZERO, MusicBoxRegistry.BLOCK.get().defaultBlockState().setValue(MusicBoxBlock.FACING, Direction.NORTH));
        BlockPos abs = helper.absolutePos(BlockPos.ZERO);
        check(helper.getLevel().getBlockEntity(abs) instanceof MusicBoxBlockEntity, "box block entity at " + abs);
        MusicBoxBlockEntity be = (MusicBoxBlockEntity) helper.getLevel().getBlockEntity(abs);
        be.inventory().setItem(0, score);
        be.inventory().setItem(1, new ItemStack(item("xercamusic:guitar")));
        return be;
    }

    private static boolean flag(ServerLevel level, BlockPos abs, net.minecraft.world.level.block.state.properties.BooleanProperty p) {
        BlockState s = level.getBlockState(abs);
        check(s.is(MusicBoxRegistry.BLOCK.get()), "music box expected at " + abs + ", found " + s);
        return s.getValue(p);
    }

    private static long pos(ServerLevel level, BlockPos abs) {
        return PlaybackServer.positionTicks(level, abs);
    }

    /** TP1：暂停保留位置；继续从那里往后；方块状态、状态码跟着变。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpPauseResume(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), LONG));
        BlockPos abs = be.getBlockPos();
        long[] paused = {-1};
        helper.startSequence()
                .thenExecute(() -> checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.play(), "play"))
                .thenIdle(LEAD + 12)
                .thenExecute(() -> {
                    be.pause();
                    paused[0] = be.pausedTicks();
                    check(paused[0] >= 8 && paused[0] <= 20, "paused position about 12 ticks in: " + paused[0]);
                    check(!PlaybackServer.isPlaying(level, abs), "engine stopped");
                    check(!flag(level, abs, MusicBoxBlock.PLAYING), "block state not playing");
                    checkEq(MusicBoxBlockEntity.STATUS_PAUSED, be.status(), "status paused");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    checkEq(paused[0], be.pausedTicks(), "paused position does not move");
                    checkEq(MusicBoxBlockEntity.StartResult.STARTED, be.play(), "resume");
                    check(PlaybackServer.isPlaying(level, abs), "playing again");
                    check(be.pausedTicks() < 0, "pause marker cleared");
                    check(pos(level, abs) >= paused[0] && pos(level, abs) <= paused[0] + 2, "resumes at the paused position: " + pos(level, abs));
                    check(flag(level, abs, MusicBoxBlock.PLAYING), "block state playing");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    check(pos(level, abs) >= paused[0] + 8, "moves on after resume: " + pos(level, abs));
                    be.stop();
                })
                .thenSucceed();
    }

    /** TP2：停止回到开头（清掉暂停位置）；暂停中也能停止；再播放从头开始。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpStopResets(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), LONG));
        BlockPos abs = be.getBlockPos();
        helper.startSequence()
                .thenExecute(() -> be.play())
                .thenIdle(LEAD + 10)
                .thenExecute(() -> {
                    be.pause();
                    check(be.pausedTicks() > 0, "paused");
                    be.stop();
                    checkEq(-1L, be.pausedTicks(), "stop clears the paused position");
                    checkEq(MusicBoxBlockEntity.STATUS_STOPPED, be.status(), "status stopped");
                    be.play();
                    check(pos(level, abs) == -LEAD, "play after stop starts from the beginning: " + pos(level, abs));
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    be.stop();
                    check(!PlaybackServer.isPlaying(level, abs), "stopped while playing");
                    checkEq(-1L, be.pausedTicks(), "no paused position after stop");
                })
                .thenSucceed();
    }

    /** TP3：循环开：播完不结束、不出脉冲，一直在播；位置在一遍之内折回。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpLoopOn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), SHORT));
        BlockPos abs = be.getBlockPos();
        be.setLoop(true);
        helper.startSequence()
                .thenExecute(() -> be.play())
                .thenExecute(() -> check(PlaybackServer.isLooping(level, abs), "engine loops"))
                .thenIdle(LEAD + 40)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "still playing after 8 passes");
                    check(flag(level, abs, MusicBoxBlock.PLAYING), "block state still playing");
                    check(!flag(level, abs, MusicBoxBlock.POWERING), "no end pulse while looping");
                    check(pos(level, abs) >= 0 && pos(level, abs) < 5, "position folded into one pass: " + pos(level, abs));
                    check(PlaybackServer.elapsedTicks(level, abs) >= 30, "timeline keeps running");
                    be.stop();
                })
                .thenSucceed();
    }

    /** TP4：循环开时中途关掉 → 放完当前这一遍就正常结束（有脉冲）；循环关时中途打开 → 不再结束。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void tpLoopToggleWhilePlaying(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), SHORT));
        BlockPos abs = be.getBlockPos();
        be.setLoop(true);
        helper.startSequence()
                .thenExecute(() -> be.play())
                .thenIdle(LEAD + 23)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "looping");
                    be.setLoop(false);
                    check(!PlaybackServer.isLooping(level, abs), "engine no longer loops");
                })
                .thenWaitUntil(() -> check(!PlaybackServer.isPlaying(level, abs), "still playing"))
                .thenExecute(() -> {
                    check(!flag(level, abs, MusicBoxBlock.PLAYING), "playing reset");
                    check(flag(level, abs, MusicBoxBlock.POWERING), "natural end pulse after the loop is switched off");
                })
                .thenIdle(14)
                .thenExecute(() -> {
                    check(!flag(level, abs, MusicBoxBlock.POWERING), "pulse over");
                    be.play(); // 循环关：从头开始，会自然结束
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    be.setLoop(true);
                    check(PlaybackServer.isLooping(level, abs), "switched on while playing");
                })
                .thenIdle(LEAD + 25)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "keeps playing past the end");
                    check(!flag(level, abs, MusicBoxBlock.POWERING), "no pulse");
                    be.stop();
                })
                .thenSucceed();
    }

    /** TP5：红石上升沿：播放 ↔ 暂停；第二次上升沿暂停后第三次从暂停的位置继续。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpRedstoneToggle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), LONG));
        BlockPos abs = be.getBlockPos();
        BlockPos power = BlockPos.ZERO.above();
        long[] paused = {-1};
        helper.startSequence()
                .thenExecute(() -> helper.setBlock(power, Blocks.REDSTONE_BLOCK))
                .thenIdle(LEAD + 10)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "rising edge plays");
                    helper.setBlock(power, Blocks.AIR);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "falling edge does nothing");
                    helper.setBlock(power, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(!PlaybackServer.isPlaying(level, abs), "second rising edge pauses");
                    paused[0] = be.pausedTicks();
                    check(paused[0] > 0, "paused position " + paused[0]);
                    helper.setBlock(power, Blocks.AIR);
                })
                .thenIdle(6)
                .thenExecute(() -> {
                    checkEq(paused[0], be.pausedTicks(), "position kept while paused");
                    helper.setBlock(power, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(PlaybackServer.isPlaying(level, abs), "third rising edge resumes");
                    check(pos(level, abs) >= paused[0] && pos(level, abs) <= paused[0] + 6,
                            "resumed at " + pos(level, abs) + ", paused at " + paused[0]);
                    be.stop();
                })
                .thenSucceed();
    }

    /** TP6：循环开关和暂停位置存进方块实体的存档；暂停后换了内容 → 位置作废。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpPersistence(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), LONG));
        BlockPos abs = be.getBlockPos();
        be.setLoop(true);
        helper.startSequence()
                .thenExecute(() -> be.play())
                .thenIdle(LEAD + 8)
                .thenExecute(() -> {
                    be.pause();
                    long paused = be.pausedTicks();
                    check(paused > 0, "paused in the music: " + paused);
                    CompoundTag saved = be.saveWithoutMetadata();
                    MusicBoxBlockEntity copy = new MusicBoxBlockEntity(abs, level.getBlockState(abs));
                    copy.load(saved);
                    check(copy.isLoop(), "loop flag survives");
                    checkEq(paused, copy.pausedTicks(), "paused position survives");
                    checkEq(MusicBoxBlockEntity.STATUS_PAUSED, copy.status(), "status after reload");
                    // 换内容：暂停的位置作废
                    be.inventory().setItem(1, new ItemStack(item("xercamusic:cello")));
                    checkEq(-1L, be.pausedTicks(), "changed instrument clears the paused position");
                    checkEq(MusicBoxBlockEntity.STATUS_STOPPED, be.status(), "status after content change");
                    be.setLoop(false);
                    CompoundTag saved2 = be.saveWithoutMetadata();
                    check(!saved2.contains("loop") || !saved2.getBoolean("loop"), "loop off is not stored as on");
                })
                .thenSucceed();
    }

    /** TP7：界面按钮：播放 / 暂停 / 停止 / 循环（服务端处理），ContainerData 反映状态与循环。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void tpMenuButtons(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity be = box(helper, score(level.getServer(), LONG));
        BlockPos abs = be.getBlockPos();
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "fke_tp"));
        MusicBoxMenu m = (MusicBoxMenu) be.createMenu(1, p.getInventory(), p);
        check(!m.loop(), "loop off at first");
        check(m.clickMenuButton(p, MusicBoxMenu.BUTTON_LOOP), "loop button handled");
        check(m.loop() && be.isLoop(), "loop on");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        check(PlaybackServer.isPlaying(level, abs), "play button");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PAUSE);
        check(!PlaybackServer.isPlaying(level, abs), "pause button");
        checkEq(MusicBoxBlockEntity.STATUS_PAUSED, m.status(), "menu shows paused");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PLAY);
        check(PlaybackServer.isPlaying(level, abs), "play resumes");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_STOP);
        check(!PlaybackServer.isPlaying(level, abs), "stop button");
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "menu shows stopped");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_PAUSE);
        checkEq(MusicBoxBlockEntity.STATUS_STOPPED, m.status(), "pause while stopped does nothing");
        m.clickMenuButton(p, MusicBoxMenu.BUTTON_LOOP);
        check(!m.loop() && !be.isLoop(), "loop off again");
        helper.succeed();
    }
}
