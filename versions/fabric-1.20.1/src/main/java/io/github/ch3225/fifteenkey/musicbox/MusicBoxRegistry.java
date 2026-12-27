package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.platform.Reg;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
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

/** 合奏音乐盒的注册（方块、物品、方块实体、界面）；两端都加载，不引用客户端类。 */
public final class MusicBoxRegistry {
    public static Reg<Block> BLOCK;
    public static Reg<Item> ITEM;
    public static Reg<BlockEntityType<MusicBoxBlockEntity>> BLOCK_ENTITY;
    public static Reg<MenuType<MusicBoxMenu>> MENU;

    /** Music Maker 自己的音乐盒物品。 */
    public static final ResourceLocation MUSIC_MAKER_BOX = new ResourceLocation("xercamusic", "music_box");

    private MusicBoxRegistry() {
    }

    /** 在 onInitialize 里调用（两端）。 */
    public static void register() {
        // 方块属性照 Music Maker 音乐盒：木头的颜色 / 声音 / 硬度 2、抗爆 6，可被岩浆点燃，不导电
        BLOCK = Reg.of(BuiltInRegistries.BLOCK, "music_box", new MusicBoxBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS)
                        .strength(2.0f, 6.0f).sound(SoundType.WOOD).noOcclusion().isRedstoneConductor((s, g, p) -> false)));
        ITEM = Reg.of(BuiltInRegistries.ITEM, "music_box", new BlockItem(BLOCK.get(), new Item.Properties()));
        BLOCK_ENTITY = Reg.of(BuiltInRegistries.BLOCK_ENTITY_TYPE, "music_box",
                FabricBlockEntityTypeBuilder.create(MusicBoxBlockEntity::new, BLOCK.get()).build());
        ((BlockItem) ITEM.get()).registerBlocks(Item.BY_BLOCK, ITEM.get());
        MENU = Reg.of(BuiltInRegistries.MENU, "music_box", new MenuType<>(MusicBoxMenu::new, FeatureFlags.VANILLA_SET));
        MusicBoxTakeover.register();
    }
}
