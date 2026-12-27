package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.platform.Reg;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

/**
 * 我们自己的两个创造栏（决策 #27），内容与 Forge 版相同：“十五键合奏”放合奏音乐盒和节拍器，“总谱”只放总谱。
 * Fabric 不能指定排在哪一栏后面，两栏的先后就是注册的先后。
 *
 * <p>预置总谱的列表来自服务端同步的数据（{@link PresetScoreManager#clientList()}），内容在每次建栏时现读；
 * 列表变了由 {@code PresetScoreClient} 强制重建创造栏。</p>
 */
public final class CreativeTabs {
    /** 注册名 {@code fifteen_key_ensemble:main}，标题语言键 {@code itemGroup.fifteen_key_ensemble.main}，图标 = 合奏音乐盒。 */
    public static Reg<CreativeModeTab> MAIN;

    /** 注册名 {@code fifteen_key_ensemble:scores}，标题语言键 {@code itemGroup.fifteen_key_ensemble.scores}，图标 = 总谱。 */
    public static Reg<CreativeModeTab> SCORES;

    private CreativeTabs() {
    }

    /** 在 onInitialize 里调用（两端）。 */
    public static void register() {
        MAIN = Reg.of(BuiltInRegistries.CREATIVE_MODE_TAB, "main", FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.fifteen_key_ensemble.main"))
                .icon(() -> new ItemStack(MusicBoxRegistry.ITEM.get()))
                .displayItems(CreativeTabs::fillMain)
                .build());
        SCORES = Reg.of(BuiltInRegistries.CREATIVE_MODE_TAB, "scores", FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.fifteen_key_ensemble.scores"))
                .icon(() -> new ItemStack(ScoreRegistry.SCORE.get()))
                .displayItems(CreativeTabs::fillScores)
                .build());
    }

    /** “总谱”栏里的内容：空白总谱、预置总谱（按列表顺序，数据包加的也在里面）。 */
    public static void fillScores(CreativeModeTab.ItemDisplayParameters params, CreativeModeTab.Output output) {
        output.accept(new ItemStack(ScoreRegistry.SCORE.get())); // 不带 NBT = 空白总谱
        for (PresetScores.Summary s : PresetScoreManager.clientList()) {
            ItemStack p = new ItemStack(ScoreRegistry.SCORE.get());
            p.getOrCreateTag().putString(ScoreItem.KEY_PRESET, s.id());
            output.accept(p);
        }
    }

    /** “十五键合奏”栏里的内容：合奏音乐盒、节拍器。 */
    public static void fillMain(CreativeModeTab.ItemDisplayParameters params, CreativeModeTab.Output output) {
        output.accept(new ItemStack(MusicBoxRegistry.ITEM.get()));
        output.accept(new ItemStack(MetronomeRegistry.ITEM.get()));
    }
}
