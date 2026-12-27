package io.github.ch3225.fifteenkey.mm;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.block.Blocks;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

/**
 * Music Maker 自己的音乐盒（方块 xercamusic:music_box）：判断、读出并清空它的内容。只在服务端调用。
 *
 * <p>用它的公开方法（upstream/neoforge-1.21.1 有）：{@code TileEntityMusicBox.getSheetStack / getInstrument /
 * removeSheetStack / removeInstrument}。清空后再把方块换掉，它的 {@code onRemove} 就不会把乐谱和乐器弹出来。</p>
 */
public final class MusicMakerMusicBox {
    private MusicMakerMusicBox() {
    }

    /** 方块里的东西：乐谱（可为空）、乐器物品（可为空）。 */
    public record Contents(ItemStack sheet, ItemStack instrument) {
    }

    /** 是不是 Music Maker 的音乐盒方块。 */
    public static boolean isOriginal(BlockState state) {
        return state.getBlock() == Blocks.MUSIC_BOX;
    }

    /** 原方块的 POWERED（它的方块状态里没有时 false）。 */
    public static boolean powered(BlockState state) {
        return state.hasProperty(BlockMusicBox.POWERED) && state.getValue(BlockMusicBox.POWERED);
    }

    /**
     * 取出原音乐盒里的乐谱和乐器，并把原方块实体清空（会照它自己的做法通知客户端）。
     * 不是原音乐盒的方块实体时返回两个空物品。
     */
    public static Contents takeContents(Level level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TileEntityMusicBox te)) {
            return new Contents(ItemStack.EMPTY, ItemStack.EMPTY);
        }
        ItemStack sheet = te.getSheetStack().copy();
        IItemInstrument ins = te.getInstrument();
        ItemStack insStack = ins instanceof Item item ? new ItemStack(item) : ItemStack.EMPTY;
        te.removeSheetStack();
        te.removeInstrument();
        return new Contents(sheet, insStack);
    }
}
