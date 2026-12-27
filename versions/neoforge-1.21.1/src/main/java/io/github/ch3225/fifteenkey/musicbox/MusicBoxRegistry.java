package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

/** 合奏音乐盒的注册（方块、物品、方块实体、界面）与创造栏；两端都加载，不引用客户端类。 */
public final class MusicBoxRegistry {
    public static Supplier<Block> BLOCK;
    public static Supplier<Item> ITEM;
    public static Supplier<BlockEntityType<MusicBoxBlockEntity>> BLOCK_ENTITY;
    public static Supplier<MenuType<MusicBoxMenu>> MENU;

    /** Music Maker 自己的音乐盒物品（创造栏里我们的排在它后面）。 */
    public static final ResourceLocation MUSIC_MAKER_BOX = ResourceLocation.fromNamespaceAndPath("xercamusic", "music_box");

    private MusicBoxRegistry() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register() {
        // 方块属性照 Music Maker 音乐盒：木头的颜色 / 声音 / 硬度 2、抗爆 6，可被岩浆点燃，不导电
        BLOCK = Platform.register(BuiltInRegistries.BLOCK, "music_box", () -> new MusicBoxBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava()
                        .instrument(NoteBlockInstrument.BASS).strength(2.0f, 6.0f).sound(SoundType.WOOD)
                        .noOcclusion().isRedstoneConductor((s, g, p) -> false)));
        ITEM = Platform.register(BuiltInRegistries.ITEM, "music_box",
                () -> new BlockItem(BLOCK.get(), new Item.Properties()));
        BLOCK_ENTITY = Platform.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, "music_box",
                () -> Platform.blockEntityType(MusicBoxBlockEntity::new, BLOCK.get()));
        MENU = Platform.register(BuiltInRegistries.MENU, "music_box",
                () -> Platform.menuType(MusicBoxMenu::new));
    }
}
