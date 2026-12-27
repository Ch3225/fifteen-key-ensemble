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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

/**
 * 合奏音乐盒的同步（决策 #16）。经界面按钮和红石操作（只有这两个入口带动同伴）。
 *
 * <p>同步按内容认同一首曲子、范围 32 格，会跨到别的测试结构里：所以单独一个批次，而且每个测试用自己的音高。
 * 几个盒子竖着叠放（间隔 3 格），不占到旁边测试的位置。</p>
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class MusicBoxSyncGameTests {
    private static final String TEMPLATE = "empty";
    private static final String BATCH = "musicbox_sync";
    /** 一个长音：120 bpm 下约 20 秒。 */
    private static final int LONG = 480 * 40;

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new GameTestAssertException(message);
        }
    }

    private static void checkEq(Object expected, Object actual, String what) {
        if (!expected.equals(actual)) {
            throw new GameTestAssertException(what + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    /** 一个声部、一个长音的总谱，每次调用是一个新 id；pitch 相同 = 同一首曲子。 */
    private static ItemStack score(ServerLevel level, int pitch) {
        Part part = new Part("P1", 0, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, LONG, 90, pitch)))));
        UUID id = UUID.randomUUID();
        Score s = new Score(new ScoreMeta("Sync " + id, "", 1), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, List.of(part));
        check(ScoreStorage.get(level.getServer()).save(id, s), "save score");
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, "Sync");
        tag.putInt(ScoreItem.KEY_BPS, 8);
        CompoundTag p = new CompoundTag();
        p.putString(ScoreItem.PART_NAME, "P1");
        p.putInt(ScoreItem.PART_INS, 0);
        p.putInt(ScoreItem.PART_NOTES, 1);
        ListTag parts = new ListTag();
        parts.add(p);
        tag.put(ScoreItem.KEY_PARTS, parts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    /** 在相对高度 y 放一个盒子；instrument 为 null 时不放乐器。 */
    private static MusicBoxBlockEntity box(GameTestHelper helper, int y, int pitch, String instrument) {
        BlockPos rel = new BlockPos(0, y, 0);
        helper.setBlock(rel, MusicBoxRegistry.BLOCK.get().defaultBlockState().setValue(MusicBoxBlock.FACING, Direction.NORTH));
        BlockPos abs = helper.absolutePos(rel);
        check(helper.getLevel().getBlockEntity(abs) instanceof MusicBoxBlockEntity, "box block entity at " + abs);
        MusicBoxBlockEntity be = (MusicBoxBlockEntity) helper.getLevel().getBlockEntity(abs);
        be.inventory().setItem(0, score(helper.getLevel(), pitch));
        if (instrument != null) {
            be.inventory().setItem(1, new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation("xercamusic", instrument))));
        }
        return be;
    }

    /** 像玩家那样点界面按钮。 */
    private static void click(GameTestHelper helper, MusicBoxBlockEntity be, int button) {
        FakePlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "fke_sync"));
        check(((MusicBoxMenu) be.createMenu(1, p.getInventory(), p)).clickMenuButton(p, button), "button " + button);
    }

    private static boolean playing(MusicBoxBlockEntity be) {
        return be.isPlaying();
    }

    private static long elapsed(MusicBoxBlockEntity be) {
        return PlaybackServer.elapsedTicks((ServerLevel) be.getLevel(), be.getBlockPos());
    }

    /** SY1：播放（含空小节）、暂停、继续、循环、停止一起动作；别的曲子、没有乐器的盒子不动。 */
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 200)
    public static void syncTransport(GameTestHelper helper) {
        MusicBoxBlockEntity a = box(helper, 0, 61, "guitar");
        MusicBoxBlockEntity b = box(helper, 3, 61, "cello");
        MusicBoxBlockEntity other = box(helper, 6, 62, "violin");
        MusicBoxBlockEntity silent = box(helper, 9, 61, null);
        click(helper, a, MusicBoxMenu.BUTTON_SYNC);
        check(a.isSync() && !b.isSync(), "only the operated box is switched on");
        check(!playing(a) && !playing(b), "switching sync on plays nothing");
        helper.startSequence()
                .thenExecute(() -> {
                    click(helper, a, MusicBoxMenu.BUTTON_PLAY);
                    check(playing(a) && playing(b), "both play");
                    check(elapsed(a) < 0, "empty measure first: " + elapsed(a));
                    checkEq(elapsed(a), elapsed(b), "same position");
                    check(!playing(other), "other music stays");
                    check(!playing(silent), "box without instrument stays");
                })
                .thenIdle(92) // 两个空小节 80 tick（决策 #66），再放 12 tick
                .thenExecute(() -> {
                    checkEq(elapsed(a), elapsed(b), "still together");
                    click(helper, a, MusicBoxMenu.BUTTON_PAUSE);
                    check(!playing(a) && !playing(b), "both paused");
                    check(a.pausedTicks() > 0, "paused in the music: " + a.pausedTicks());
                    checkEq(a.pausedTicks(), b.pausedTicks(), "same paused position");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    click(helper, a, MusicBoxMenu.BUTTON_PLAY);
                    check(playing(a) && playing(b), "both resume");
                    checkEq(elapsed(a), elapsed(b), "same resume position");
                    click(helper, a, MusicBoxMenu.BUTTON_LOOP);
                    check(a.isLoop() && b.isLoop(), "loop on both");
                    check(PlaybackServer.isLooping(helper.getLevel(), b.getBlockPos()), "peer engine loops");
                    check(!other.isLoop(), "other music keeps its loop switch");
                    click(helper, a, MusicBoxMenu.BUTTON_STOP);
                    check(!playing(a) && !playing(b), "both stopped");
                    checkEq(-1L, b.pausedTicks(), "no paused position");
                })
                .thenSucceed();
    }

    /** SY2：没勾同步不带动；勾上后，单独播放到一半的同伴被拉到同一进度；内容变化导致的停止不带动。 */
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 200)
    public static void syncPullsPeer(GameTestHelper helper) {
        MusicBoxBlockEntity a = box(helper, 0, 63, "guitar");
        MusicBoxBlockEntity b = box(helper, 3, 63, "cello");
        helper.startSequence()
                .thenExecute(() -> {
                    click(helper, a, MusicBoxMenu.BUTTON_PLAY);
                    check(playing(a) && !playing(b), "without sync only this box plays");
                    click(helper, a, MusicBoxMenu.BUTTON_STOP);
                    click(helper, b, MusicBoxMenu.BUTTON_PLAY);
                })
                .thenIdle(95) // 两个空小节 80 tick（决策 #66），再放 15 tick
                .thenExecute(() -> {
                    check(elapsed(b) > 0, "peer is in the middle: " + elapsed(b));
                    click(helper, a, MusicBoxMenu.BUTTON_SYNC);
                    click(helper, a, MusicBoxMenu.BUTTON_PLAY);
                    checkEq(elapsed(a), elapsed(b), "peer pulled to the same position");
                    check(elapsed(b) < 0, "from the empty measure: " + elapsed(b));
                    a.inventory().setItem(1, ItemStack.EMPTY);
                    check(!playing(a), "content change stops this box");
                    check(playing(b), "but not the peer");
                    b.stop();
                })
                .thenSucceed();
    }

    /** SY3：两个都勾同步、同时收到红石：都在播放（后处理的那个不能把大家切回暂停）；下一个上升沿一起暂停。 */
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 200)
    public static void syncRedstone(GameTestHelper helper) {
        MusicBoxBlockEntity a = box(helper, 0, 64, "guitar");
        MusicBoxBlockEntity b = box(helper, 3, 64, "cello");
        a.setSync(true);
        b.setSync(true);
        BlockPos powerA = new BlockPos(0, 1, 0), powerB = new BlockPos(0, 4, 0);
        helper.startSequence()
                .thenExecute(() -> {
                    helper.setBlock(powerA, Blocks.REDSTONE_BLOCK);
                    helper.setBlock(powerB, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    check(playing(a) && playing(b), "both keep playing");
                    checkEq(elapsed(a), elapsed(b), "same position");
                    helper.setBlock(powerA, Blocks.AIR);
                    helper.setBlock(powerB, Blocks.AIR);
                })
                .thenIdle(50)
                .thenExecute(() -> {
                    helper.setBlock(powerA, Blocks.REDSTONE_BLOCK);
                    helper.setBlock(powerB, Blocks.REDSTONE_BLOCK);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    check(!playing(a) && !playing(b), "both stay paused");
                    checkEq(a.pausedTicks(), b.pausedTicks(), "same paused position");
                    a.stop();
                    b.stop();
                })
                .thenSucceed();
    }

    /** SY4：同步开关进存档（关着时不写）；超过 32 格的盒子不带动。 */
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 200)
    public static void syncSavedAndRange(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MusicBoxBlockEntity a = box(helper, 0, 65, "guitar");
        MusicBoxBlockEntity far = box(helper, 40, 65, "cello");
        check(!a.isSync() && !a.saveWithoutMetadata().contains("sync"), "off by default and not stored");
        a.setSync(true);
        MusicBoxBlockEntity copy = new MusicBoxBlockEntity(a.getBlockPos(), level.getBlockState(a.getBlockPos()));
        copy.load(a.saveWithoutMetadata());
        check(copy.isSync(), "sync survives reload");
        helper.startSequence()
                .thenExecute(() -> {
                    click(helper, a, MusicBoxMenu.BUTTON_PLAY);
                    check(playing(a) && !playing(far), "out of range stays");
                    click(helper, a, MusicBoxMenu.BUTTON_STOP);
                })
                .thenSucceed();
    }
}
