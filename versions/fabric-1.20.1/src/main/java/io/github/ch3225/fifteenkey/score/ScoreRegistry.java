package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.platform.Platform;
import io.github.ch3225.fifteenkey.platform.Reg;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;

/** 总谱相关的注册（物品、配方序列化器）与事件；两端都加载，不引用任何客户端类。 */
public final class ScoreRegistry {
    public static Reg<Item> SCORE;
    public static Reg<RecipeSerializer<ScoreMergeRecipe>> MERGE;
    public static Reg<RecipeSerializer<ScoreSplitRecipe>> SPLIT;

    /** Music Maker 的创造栏（其源码里注册为 music_tab）。 */
    public static final ResourceLocation MUSIC_MAKER_TAB = new ResourceLocation("xercamusic", "music_tab");

    private ScoreRegistry() {
    }

    /** 在 onInitialize 里调用（两端）。 */
    public static void register() {
        SCORE = Reg.of(BuiltInRegistries.ITEM, "score", new ScoreItem(new Item.Properties()));
        MERGE = Reg.of(BuiltInRegistries.RECIPE_SERIALIZER, "score_merge",
                new SimpleCraftingRecipeSerializer<>(ScoreMergeRecipe::new));
        SPLIT = Reg.of(BuiltInRegistries.RECIPE_SERIALIZER, "score_split",
                new SimpleCraftingRecipeSerializer<>(ScoreSplitRecipe::new));
        // Music Maker 的栏里只留空白总谱；其余在我们自己的两栏里（CreativeTabs）
        ItemGroupEvents.modifyEntriesEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, MUSIC_MAKER_TAB))
                .register(entries -> {
                    ItemStack score = new ItemStack(SCORE.get()); // 不带 NBT = 空白总谱
                    Item sheet = MusicSheets.sheetItem();
                    if (sheet == null) {
                        entries.accept(score);
                    } else {
                        // 放在乐谱后面；乐谱不在这个栏里时追加到末尾
                        entries.addAfter(sheet, score);
                    }
                });
        PresetScoreManager.register();
        CreativeTabs.register();
        Platform.onServerStopped(ScoreStorage::clear);
    }
}
