package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 我们自己的两个创造栏（决策 #27），排在 Music Maker 的栏后面：
 * <ul>
 * <li>“十五键合奏”：合奏音乐盒、节拍器——以后新做的方块和物品也放这里；</li>
 * <li>“总谱”：只放总谱——空白的、每个预置的（数据包里有几首就有几首）。</li>
 * </ul>
 * Music Maker 的栏里只留空白总谱（见 {@link ScoreRegistry}）。
 *
 * <p>预置总谱的列表来自服务端同步的数据（{@link PresetScoreManager#clientList()}，客户端存一份），
 * 内容在每次建栏时现读；列表变了由 {@code PresetScoreClient} 强制重建创造栏——机制与原来放在 Music Maker 栏里时完全相同。
 * 每个预置一个物品，NBT 只有 preset id，服务端第一次见到时才实例化。</p>
 */
public final class CreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, KeyboardTheme.MOD_ID);

    /** 注册名 {@code fifteen_key_ensemble:main}，标题语言键 {@code itemGroup.fifteen_key_ensemble.main}，图标 = 合奏音乐盒。 */
    public static final RegistryObject<CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.fifteen_key_ensemble.main"))
            .icon(() -> new ItemStack(MusicBoxRegistry.ITEM.get()))
            .withTabsBefore(ResourceKey.create(Registries.CREATIVE_MODE_TAB, ScoreRegistry.MUSIC_MAKER_TAB))
            .displayItems(CreativeTabs::fillMain)
            .build());

    /** 注册名 {@code fifteen_key_ensemble:scores}，标题语言键 {@code itemGroup.fifteen_key_ensemble.scores}，图标 = 总谱。 */
    public static final RegistryObject<CreativeModeTab> SCORES = TABS.register("scores", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.fifteen_key_ensemble.scores"))
            .icon(() -> new ItemStack(ScoreRegistry.SCORE.get()))
            .withTabsBefore(MAIN.getKey())
            .displayItems(CreativeTabs::fillScores)
            .build());

    private CreativeTabs() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register(IEventBus modBus) {
        TABS.register(modBus);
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
