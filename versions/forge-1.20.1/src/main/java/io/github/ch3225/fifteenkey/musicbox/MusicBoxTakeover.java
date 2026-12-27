package io.github.ch3225.fifteenkey.musicbox;

import net.minecraft.world.InteractionHand;
import io.github.ch3225.fifteenkey.platform.Platform;
import io.github.ch3225.fifteenkey.mm.MusicMakerMusicBox;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 接替 Music Maker 自己的音乐盒（决策 #4）：
 * <ul>
 *   <li>右键世界里的原版音乐盒：就地换成我们的，把它的乐谱放进谱子格、乐器放进第 1 个乐器格，然后打开我们的界面。
 *       右键方块事件在两端都取消（结果 = 成功），原版方块的 use 和手里物品的 useOn
 *       都不会运行（Music Maker 往音乐盒里塞乐谱 / 乐器就是这两条路）。潜行且手里有东西时不接管，与原版“潜行时用物品”一致。</li>
 *   <li>放下原版音乐盒（放置方块事件，只在服务端触发）：立刻换成我们的。</li>
 * </ul>
 * 换之前先清空原方块实体，所以它的 onRemove 不会把东西弹出来；朝向和 powered 沿用原方块的。
 */
public final class MusicBoxTakeover {
    private MusicBoxTakeover() {
    }

    static void register() {
        Platform.onRightClickBlock(MusicBoxTakeover::onRightClickBlock);
        Platform.onBlockPlaced(MusicBoxTakeover::onPlace);
    }

    private static @Nullable InteractionResult onRightClickBlock(Player player, Level level, InteractionHand hand, BlockPos pos) {
        if (!MusicMakerMusicBox.isOriginal(level.getBlockState(pos))) {
            return null;
        }
        if (player.isSecondaryUseActive()
                && (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty())) {
            return null;
        }
        if (level instanceof ServerLevel sl) {
            MusicBoxBlockEntity be = takeOver(sl, pos);
            if (be != null && player instanceof ServerPlayer sp) {
                sp.openMenu(be);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void onPlace(ServerLevel sl, BlockPos pos, BlockState placed) {
        if (MusicMakerMusicBox.isOriginal(placed)) {
            takeOver(sl, pos);
        }
    }

    /**
     * 把 pos 处的原版音乐盒换成我们的（服务端）。
     *
     * @return 新的方块实体；pos 处不是原版音乐盒时 null
     */
    public static @Nullable MusicBoxBlockEntity takeOver(ServerLevel level, BlockPos pos) {
        BlockState old = level.getBlockState(pos);
        if (!MusicMakerMusicBox.isOriginal(old)) {
            return null;
        }
        MusicMakerMusicBox.Contents contents = MusicMakerMusicBox.takeContents(level, pos);
        BlockState ours = MusicBoxRegistry.BLOCK.get().defaultBlockState()
                .setValue(MusicBoxBlock.POWERED, MusicMakerMusicBox.powered(old));
        if (old.hasProperty(HorizontalDirectionalBlock.FACING)) {
            ours = ours.setValue(MusicBoxBlock.FACING, old.getValue(HorizontalDirectionalBlock.FACING));
        }
        level.setBlock(pos, ours, Block.UPDATE_ALL);
        MusicBoxBlockEntity be = level.getBlockEntity(pos) instanceof MusicBoxBlockEntity b ? b : null;
        put(level, pos, be, MusicBoxRules.SCORE_SLOT, contents.sheet());
        put(level, pos, be, 1, contents.instrument());
        return be;
    }

    /** 放进格子；方块没换成功（不应发生）时掉在原地，不让东西消失。 */
    private static void put(ServerLevel level, BlockPos pos, @Nullable MusicBoxBlockEntity be, int slot, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        if (be != null) {
            be.inventory().setItem(slot, stack);
        } else {
            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack);
        }
    }
}
