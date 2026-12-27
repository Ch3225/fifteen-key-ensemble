package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;

import java.util.function.Supplier;

/** 总谱相关的注册（物品、配方序列化器、创造栏）；两端都加载，不引用任何客户端类。事件订阅在平台层。 */
public final class ScoreRegistry {
    public static Supplier<Item> SCORE;
    public static Supplier<RecipeSerializer<ScoreMergeRecipe>> MERGE;
    public static Supplier<RecipeSerializer<ScoreSplitRecipe>> SPLIT;

    /** Music Maker 的创造栏（其源码 Items.MUSIC_TAB = TABS.register("music_tab", ...)）。 */
    public static final ResourceLocation MUSIC_MAKER_TAB =
            ResourceLocation.fromNamespaceAndPath("xercamusic", "music_tab");

    private ScoreRegistry() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register() {
        SCORE = Platform.register(BuiltInRegistries.ITEM, "score", () -> new ScoreItem(new Item.Properties()));
        MERGE = Platform.register(BuiltInRegistries.RECIPE_SERIALIZER, "score_merge",
                () -> new SimpleCraftingRecipeSerializer<>(ScoreMergeRecipe::new));
        SPLIT = Platform.register(BuiltInRegistries.RECIPE_SERIALIZER, "score_split",
                () -> new SimpleCraftingRecipeSerializer<>(ScoreSplitRecipe::new));
        CreativeTabs.register();
    }
}
