package io.github.ch3225.fifteenkey.loot;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.NestedLootTable;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;

import java.util.Set;

/**
 * 把自带的曲谱和乐器挂进原版的战利品表（决策 #69）：生存模式里开箱子、打怪、钓鱼、猫的礼物、和猪灵交易都可能得到。
 *
 * <p>这里只做一件事：{@link #TARGETS} 里的原版表加载时，各加载器的入口给它加一个池子（{@link #pool}），
 * 池子里只有一项——引用我们自己的表 {@code fifteen_key_ensemble:inject/<原版表的路径>}。
 * 出什么、多大概率、要什么条件（玩家击杀、下雨……）都写在那张表里，是数据，数据包可以覆盖；
 * 表和下面的清单由 {@code tools/gen_loot.py} 生成。</p>
 *
 * <p>这个类只用原版的类，三个加载器共用；加池子的那一步各加载器的写法不同，在各自的入口里
 * （Forge、NeoForge：战利品表加载事件；Fabric：战利品表修改事件，只改内置的表）。</p>
 */
public final class LootInjection {
    /** 池子的名字：Forge 系的池子有名字，同一张表里不能重名。 */
    public static final String POOL_NAME = KeyboardTheme.MOD_ID + "_inject";

    // <targets>
    private static final Set<String> TARGETS = Set.of(
            "chests/abandoned_mineshaft",
            "chests/ancient_city",
            "chests/bastion_other",
            "chests/buried_treasure",
            "chests/desert_pyramid",
            "chests/end_city_treasure",
            "chests/igloo_chest",
            "chests/jungle_temple",
            "chests/nether_bridge",
            "chests/pillager_outpost",
            "chests/ruined_portal",
            "chests/shipwreck_map",
            "chests/shipwreck_supply",
            "chests/shipwreck_treasure",
            "chests/simple_dungeon",
            "chests/stronghold_corridor",
            "chests/stronghold_crossing",
            "chests/stronghold_library",
            "chests/underwater_ruin_big",
            "chests/underwater_ruin_small",
            "chests/village/village_desert_house",
            "chests/village/village_plains_house",
            "chests/village/village_savanna_house",
            "chests/village/village_snowy_house",
            "chests/village/village_taiga_house",
            "chests/village/village_temple",
            "chests/woodland_mansion",
            "entities/phantom",
            "entities/pillager",
            "entities/witch",
            "entities/zombie",
            "gameplay/cat_morning_gift",
            "gameplay/fishing/treasure",
            "gameplay/piglin_bartering");
    // </targets>

    private LootInjection() {
    }

    /** 这张表是不是我们要挂东西的原版表。 */
    public static boolean wants(ResourceLocation table) {
        return "minecraft".equals(table.getNamespace()) && TARGETS.contains(table.getPath());
    }

    /** 挂到这张原版表上的内容在哪张表里。 */
    public static ResourceLocation ours(ResourceLocation table) {
        return ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "inject/" + table.getPath());
    }

    /** 要加到这张原版表上的池子：抽一次，抽的是我们那张表（概率和条件在那张表里）。 */
    public static LootPool.Builder pool(ResourceLocation table) {
        return LootPool.lootPool().setRolls(ConstantValue.exactly(1))
                .add(NestedLootTable.lootTableReference(ResourceKey.create(Registries.LOOT_TABLE, ours(table))));
    }
}
