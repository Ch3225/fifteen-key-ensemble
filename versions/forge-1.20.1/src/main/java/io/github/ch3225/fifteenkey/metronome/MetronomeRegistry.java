package io.github.ch3225.fifteenkey.metronome;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.resources.ResourceLocation;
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

/** 合奏节拍器的注册（方块、物品、方块实体）与创造栏；两端都加载，不引用客户端类。 */
public final class MetronomeRegistry {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, KeyboardTheme.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, KeyboardTheme.MOD_ID);

    /** 木头的颜色 / 声音，硬度同合奏音乐盒；不是完整方块（模型是一座小节拍器），不导电、不挡光。 */
    public static final RegistryObject<Block> BLOCK = BLOCKS.register("metronome", () -> new MetronomeBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS)
                    .strength(2.0f, 6.0f).sound(SoundType.WOOD).noOcclusion().isRedstoneConductor((s, g, p) -> false)));
    public static final RegistryObject<Item> ITEM = ITEMS.register("metronome",
            () -> new BlockItem(BLOCK.get(), new Item.Properties()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<MetronomeBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register(
            "metronome", () -> BlockEntityType.Builder.of(MetronomeBlockEntity::new, BLOCK.get()).build(null));

    /** Music Maker 自己的节拍器物品（创造栏里我们的排在它后面）。 */
    public static final ResourceLocation MUSIC_MAKER_METRONOME = new ResourceLocation("xercamusic", "metronome");

    private MetronomeRegistry() {
    }

    /** 在 mod 构造器里调用（两端）：注册表、创造栏、服务端事件（含手持演奏的开始关口）。 */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        // 创造栏：放在我们自己的“十五键合奏”栏里（score.CreativeTabs，决策 #27）
        MetronomeServer.registerEvents();
    }
}
