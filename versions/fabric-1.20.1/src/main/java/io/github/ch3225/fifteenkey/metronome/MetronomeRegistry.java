package io.github.ch3225.fifteenkey.metronome;

import io.github.ch3225.fifteenkey.platform.Reg;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

/** 合奏节拍器的注册（方块、物品、方块实体）；两端都加载，不引用客户端类。 */
public final class MetronomeRegistry {
    public static Reg<Block> BLOCK;
    public static Reg<Item> ITEM;
    public static Reg<BlockEntityType<MetronomeBlockEntity>> BLOCK_ENTITY;

    /** Music Maker 自己的节拍器物品。 */
    public static final ResourceLocation MUSIC_MAKER_METRONOME = new ResourceLocation("xercamusic", "metronome");

    private MetronomeRegistry() {
    }

    /** 在 onInitialize 里调用（两端）：注册表、服务端事件（含手持演奏的开始关口）。 */
    public static void register() {
        // 木头的颜色 / 声音，硬度同合奏音乐盒；不是完整方块，不导电、不挡光
        BLOCK = Reg.of(BuiltInRegistries.BLOCK, "metronome", new MetronomeBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS)
                        .strength(2.0f, 6.0f).sound(SoundType.WOOD).noOcclusion().isRedstoneConductor((s, g, p) -> false)));
        ITEM = Reg.of(BuiltInRegistries.ITEM, "metronome", new BlockItem(BLOCK.get(), new Item.Properties()));
        BLOCK_ENTITY = Reg.of(BuiltInRegistries.BLOCK_ENTITY_TYPE, "metronome",
                FabricBlockEntityTypeBuilder.create(MetronomeBlockEntity::new, BLOCK.get()).build());
        ((BlockItem) ITEM.get()).registerBlocks(Item.BY_BLOCK, ITEM.get());
        MetronomeServer.registerEvents();
    }
}
