package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 总谱相关的注册（物品、配方序列化器）与事件；两端都加载，不引用任何客户端类。 */
public final class ScoreRegistry {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, KeyboardTheme.MOD_ID);

    public static final RegistryObject<Item> SCORE = ITEMS.register("score", () -> new ScoreItem(new Item.Properties()));

    public static final RegistryObject<RecipeSerializer<ScoreMergeRecipe>> MERGE = SERIALIZERS.register(
            "score_merge", () -> new SimpleCraftingRecipeSerializer<>(ScoreMergeRecipe::new));
    public static final RegistryObject<RecipeSerializer<ScoreSplitRecipe>> SPLIT = SERIALIZERS.register(
            "score_split", () -> new SimpleCraftingRecipeSerializer<>(ScoreSplitRecipe::new));

    /** Music Maker 的创造栏（其源码 Items.MUSIC_TAB = TABS.register("music_tab", ...)）。 */
    public static final ResourceLocation MUSIC_MAKER_TAB = new ResourceLocation("xercamusic", "music_tab");

    private ScoreRegistry() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        SERIALIZERS.register(modBus);
        modBus.addListener(ScoreRegistry::onCreativeTab);
        PresetScoreManager.register();
        CreativeTabs.register(modBus);
        MinecraftForge.EVENT_BUS.addListener(ScoreRegistry::onServerStopped);
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        // 按注册名匹配 Music Maker 自己的创造栏（xercamusic:music_tab），不编译依赖 Music Maker；没装时没有这个栏，什么都不做
        if (!event.getTabKey().location().equals(MUSIC_MAKER_TAB)) {
            return;
        }
        // Music Maker 的栏里只留空白总谱（决策 #13）；其余在我们自己的两栏里（CreativeTabs）
        ItemStack score = new ItemStack(SCORE.get()); // 不带 NBT = 空白总谱
        Item sheet = MusicSheets.sheetItem();
        // 尽量放在乐谱后面；乐谱不在这个栏里（或取不到）时追加到末尾
        ItemStack anchor = sheet == null ? ItemStack.EMPTY : new ItemStack(sheet);
        if (!anchor.isEmpty() && event.getEntries().contains(anchor)) {
            event.getEntries().putAfter(anchor, score, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        } else {
            event.accept(SCORE);
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        ScoreStorage.clear();
    }
}
