package io.github.ch3225.fifteenkey.gametest;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxMenu;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRules;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Comparator;
import java.util.List;

import static io.github.ch3225.fifteenkey.gametest.MusicBoxGameTests.*;

/**
 * 音乐盒在创造模式下的填充乐器、选预置曲、选乐器（决策 #19）。走菜单上的服务端落点（网络消息只是转交到这里）。
 * 预置曲从已加载的列表里挑，不写死曲目。
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class MusicBoxCreativeGameTests {
    private static final String TEMPLATE = "empty";
    private static final int LONG = 480 * 40;

    /** 一个盒子和一个正开着它界面的玩家。 */
    private record Scene(MusicBoxBlockEntity be, FakePlayer player, MusicBoxMenu menu, MinecraftServer server) {
        ItemStack slot(int i) {
            return be.inventory().getItem(i);
        }

        void put(int i, ItemStack stack) {
            be.inventory().setItem(i, stack);
        }

        /** 背包里和 stack 完全相同的物品有几件。 */
        int has(ItemStack stack) {
            return (int) player.getInventory().items.stream().filter(s -> ItemStack.matches(s, stack)).count();
        }

        boolean inventoryEmpty() {
            return player.getInventory().isEmpty();
        }
    }

    private static Scene scene(GameTestHelper helper, boolean creative) {
        MusicBoxBlockEntity be = placeBox(helper, BlockPos.ZERO, Direction.NORTH);
        FakePlayer p = player(helper.getLevel());
        BlockPos at = be.getBlockPos();
        p.setPos(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5);
        p.getAbilities().instabuild = creative;
        MusicBoxMenu m = menu(be, p);
        p.containerMenu = m;
        return new Scene(be, p, m, helper.getLevel().getServer());
    }

    private static List<PresetScores.Summary> presetsByParts() {
        List<PresetScores.Summary> list = PresetScoreManager.summaries().stream()
                .sorted(Comparator.comparingInt((PresetScores.Summary s) -> s.parts().size())).toList();
        check(list.size() >= 2 && list.get(0).parts().size() < list.get(list.size() - 1).parts().size(),
                "need presets with different part counts");
        return list;
    }

    private static ItemStack renamedGuitar() {
        return guitar().setHoverName(Component.literal("mine"));
    }

    /** 谱子格是这首预置曲、各乐器格是它的默认乐器。 */
    private static void checkPreset(Scene s, PresetScores.Summary preset) {
        ItemStack score = s.slot(0);
        check(MusicBoxRules.isScore(score) && score.getTag().hasUUID(ScoreItem.KEY_ID), "stored score in the score slot");
        checkEq(preset.title(), score.getTag().getString(ScoreItem.KEY_TITLE), "title");
        checkEq(preset.parts().size(), MusicBoxRules.partCount(score), "part count");
        for (int slot = 1; slot <= MusicBoxRules.MAX_PARTS; slot++) {
            ItemStack expected = MusicBoxRules.defaultInstrument(score, slot - 1);
            check(ItemStack.matches(expected, s.slot(slot)), "slot " + slot + ": " + s.slot(slot) + " != " + expected);
        }
    }

    /** 填充只填空着的声部，跳过没有默认乐器的声部，不动暂存区。 */
    @GameTest(template = TEMPLATE)
    public static void mbcFill(GameTestHelper helper) {
        Scene s = scene(helper, true);
        ItemStack score = storedScore(s.server, 3, LONG); // 默认乐器：钢琴、大提琴、小提琴
        ScoreItem.parts(score.getTag()).getCompound(2).putInt(ScoreItem.PART_INS, -1);
        s.put(0, score);
        s.put(2, guitar());
        s.be.staging().setItem(0, violin());
        check(s.menu.canFill(), "something to fill");
        s.menu.clickMenuButton(s.player, MusicBoxMenu.BUTTON_FILL);
        check(ItemStack.matches(MusicBoxRules.defaultInstrument(score, 0), s.slot(1)), "part 1 filled: " + s.slot(1));
        check(s.slot(2).is(guitar().getItem()), "part 2 untouched");
        check(s.slot(3).isEmpty(), "part 3 has no default instrument");
        check(ItemStack.matches(violin(), s.be.staging().getItem(0)), "staging untouched");
        check(!s.menu.canFill(), "nothing left to fill");
        helper.succeed();
    }

    /** 选预置曲：谱子和乐器都换上、能直接播放；换到声部少的，旧乐器不进暂存区；换下来的预置曲不还；暂存区有东西也能选。 */
    @GameTest(template = TEMPLATE)
    public static void mbcPickPreset(GameTestHelper helper) {
        Scene s = scene(helper, true);
        List<PresetScores.Summary> presets = presetsByParts();
        PresetScores.Summary few = presets.get(0), many = presets.get(presets.size() - 1);
        s.be.staging().setItem(0, violin());
        s.menu.pickPreset(s.player, many.id());
        checkPreset(s, many);
        checkEq(MusicBoxBlockEntity.StartResult.STARTED, s.be.start(), "playable right away");
        s.menu.pickPreset(s.player, few.id());
        check(!s.be.isPlaying(), "changing the piece stops playback");
        checkPreset(s, few);
        check(ItemStack.matches(violin(), s.be.staging().getItem(0)), "staging keeps its item");
        for (int i = 1; i < s.be.staging().getContainerSize(); i++) {
            check(s.be.staging().getItem(i).isEmpty(), "old instruments must not go to staging");
        }
        check(s.inventoryEmpty(), "preset score and plain instruments are discarded");
        helper.succeed();
    }

    /** 换下来的自己写的总谱、原版乐谱、读不出来的总谱、带 NBT 的乐器还给玩家。 */
    @GameTest(template = TEMPLATE)
    public static void mbcPickPresetReturns(GameTestHelper helper) {
        Scene s = scene(helper, true);
        String preset = presetsByParts().get(0).id();
        ItemStack own = storedScore(s.server, 1, LONG);
        ItemStack named = renamedGuitar();
        s.put(0, own.copy());
        s.put(1, named.copy());
        s.menu.pickPreset(s.player, preset);
        checkEq(1, s.has(own), "own score returned");
        checkEq(1, s.has(named), "renamed instrument returned");

        ItemStack sheet = writtenSheet(s.server, true);
        s.put(0, sheet.copy());
        s.menu.pickPreset(s.player, preset);
        checkEq(1, s.has(sheet), "written sheet returned");

        ItemStack unreadable = storedScore(s.server, 1, LONG);
        CompoundTag tag = unreadable.getTag();
        tag.putUUID(ScoreItem.KEY_ID, java.util.UUID.randomUUID()); // 存储里没有
        s.put(0, unreadable.copy());
        s.menu.pickPreset(s.player, preset);
        checkEq(1, s.has(unreadable), "unreadable score returned");
        helper.succeed();
    }

    /** 选乐器：换上 / 清空；带 NBT 的旧乐器还给玩家；选现在这件不动它；越界声部、无效编号、无效预置无效果。 */
    @GameTest(template = TEMPLATE)
    public static void mbcPickInstrument(GameTestHelper helper) {
        Scene s = scene(helper, true);
        ItemStack score = storedScore(s.server, 2, LONG);
        ItemStack named = renamedGuitar();
        s.put(0, score.copy());
        s.put(1, named.copy());
        s.menu.pickInstrument(s.player, 0, 0); // 吉他 0：就是现在这件
        check(ItemStack.matches(named, s.slot(1)) && s.inventoryEmpty(), "same instrument kept");
        s.menu.pickInstrument(s.player, 0, 10);
        check(s.slot(1).is(cello().getItem()), "cello put in");
        checkEq(1, s.has(named), "renamed guitar returned");
        s.menu.pickInstrument(s.player, 0, -1);
        check(s.slot(1).isEmpty(), "emptied");
        checkEq(0, s.has(cello()), "plain instrument discarded");

        s.menu.pickInstrument(s.player, 2, 10);
        s.menu.pickInstrument(s.player, -1, 10);
        s.menu.pickInstrument(s.player, 0, 99);
        s.menu.pickInstrument(s.player, 0, -2);
        s.menu.pickPreset(s.player, "fifteen_key_ensemble:no_such_preset");
        check(ItemStack.matches(score, s.slot(0)), "score unchanged");
        for (int slot = 1; slot <= MusicBoxRules.MAX_PARTS; slot++) {
            check(s.slot(slot).isEmpty(), "slot " + slot + " stays empty");
        }
        helper.succeed();
    }

    /** 生存模式、或这个界面不是玩家正开着的界面：三种操作都没有效果。 */
    @GameTest(template = TEMPLATE)
    public static void mbcIgnoredWithoutPermission(GameTestHelper helper) {
        Scene s = scene(helper, false);
        ItemStack score = storedScore(s.server, 2, LONG);
        s.put(0, score.copy());
        tryAll(s);
        s.player.getAbilities().instabuild = true;
        s.player.containerMenu = s.player.inventoryMenu;
        tryAll(s);
        check(ItemStack.matches(score, s.slot(0)), "score unchanged");
        check(s.slot(1).isEmpty() && s.slot(2).isEmpty(), "no instruments appear");
        check(s.inventoryEmpty(), "nothing given");
        helper.succeed();
    }

    private static void tryAll(Scene s) {
        s.menu.clickMenuButton(s.player, MusicBoxMenu.BUTTON_FILL);
        s.menu.pickPreset(s.player, presetsByParts().get(0).id());
        s.menu.pickInstrument(s.player, 0, 10);
    }
}
