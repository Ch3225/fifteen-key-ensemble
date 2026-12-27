package io.github.ch3225.fifteenkey.metronome;

import io.github.ch3225.fifteenkey.platform.Platform;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

/** 合奏节拍器的注册（方块、物品、方块实体）与创造栏；两端都加载，不引用客户端类。 */
public final class MetronomeRegistry {
    public static Supplier<Block> BLOCK;
    public static Supplier<Item> ITEM;
    public static Supplier<BlockEntityType<MetronomeBlockEntity>> BLOCK_ENTITY;

    /** Music Maker 自己的节拍器物品（创造栏里我们的排在它后面）。 */
    public static final ResourceLocation MUSIC_MAKER_METRONOME = ResourceLocation.fromNamespaceAndPath("xercamusic", "metronome");

    private MetronomeRegistry() {
    }

    /** 在 mod 构造器里调用（两端）：注册表、手持演奏的开始关口。 */
    public static void register() {
        // 木头的颜色 / 声音，硬度同合奏音乐盒；不是完整方块（模型是一座小节拍器），不导电、不挡光
        BLOCK = Platform.register(BuiltInRegistries.BLOCK, "metronome", () -> new MetronomeBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava()
                        .instrument(NoteBlockInstrument.BASS).strength(2.0f, 6.0f).sound(SoundType.WOOD)
                        .noOcclusion().isRedstoneConductor((s, g, p) -> false)));
        ITEM = Platform.register(BuiltInRegistries.ITEM, "metronome",
                () -> new BlockItem(BLOCK.get(), new Item.Properties()));
        BLOCK_ENTITY = Platform.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, "metronome",
                () -> Platform.blockEntityType(MetronomeBlockEntity::new, BLOCK.get()));
        MetronomeServer.installGate();
    }
}
