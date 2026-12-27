package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** 合奏音乐盒的注册（方块、物品、方块实体、界面）与创造栏；两端都加载，不引用客户端类。 */
public final class MusicBoxRegistry {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, KeyboardTheme.MOD_ID);

    /** 方块属性照 Music Maker 音乐盒：木头的颜色 / 声音 / 硬度 2、抗爆 6，可被岩浆点燃，不导电。 */
    public static final RegistryObject<Block> BLOCK = BLOCKS.register("music_box", () -> new MusicBoxBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS)
                    .strength(2.0f, 6.0f).sound(SoundType.WOOD).noOcclusion().isRedstoneConductor((s, g, p) -> false)));
    public static final RegistryObject<Item> ITEM = ITEMS.register("music_box",
            () -> new BlockItem(BLOCK.get(), new Item.Properties()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<MusicBoxBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register(
            "music_box", () -> BlockEntityType.Builder.of(MusicBoxBlockEntity::new, BLOCK.get()).build(null));
    public static final RegistryObject<MenuType<MusicBoxMenu>> MENU = MENUS.register("music_box",
            () -> new MenuType<>(MusicBoxMenu::new, FeatureFlags.VANILLA_SET));

    /** Music Maker 自己的音乐盒物品（创造栏里我们的排在它后面）。 */
    public static final ResourceLocation MUSIC_MAKER_BOX = new ResourceLocation("xercamusic", "music_box");

    private MusicBoxRegistry() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
        // 创造栏：放在我们自己的“十五键合奏”栏里（score.CreativeTabs，决策 #27）
        MusicBoxTakeover.register();
    }
}
