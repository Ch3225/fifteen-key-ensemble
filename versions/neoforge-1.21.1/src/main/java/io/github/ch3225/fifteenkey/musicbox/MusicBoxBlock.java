package io.github.ch3225.fifteenkey.musicbox;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.item.Item;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 合奏音乐盒方块 fifteen_key_ensemble:music_box。右键打开界面（拿着什么都不会直接塞进去）。
 *
 * <p>方块状态：facing（放置时玩家面朝的方向，与原版音乐盒相同）、powered（红石输入）、
 * powering（播完后正在向右侧输出信号）、playing（是否在播放，{@link MusicBoxBlockEntity} 维护）。</p>
 *
 * <p>红石输出照抄原版：powering 时只在 facing 的顺时针一侧（放置者看过去的右手边）输出强度 15 的强信号；
 * 输出期间收到的输入不更新 powered（防止自己的脉冲绕回来触发自己）。方块不导电。</p>
 */
public class MusicBoxBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty POWERING = BooleanProperty.create("powering");
    public static final BooleanProperty PLAYING = BooleanProperty.create("playing");

    public static final MapCodec<MusicBoxBlock> CODEC = simpleCodec(MusicBoxBlock::new);

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    public MusicBoxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false)
                .setValue(POWERING, false).setValue(PLAYING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, POWERING, PLAYING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos()))
                .setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    /** 外形（按 facing）：底座、三级台阶、放谱子的台子、谱架；尺寸与 tools/gen_music_box.py 一致。 */
    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    static {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            SHAPES.put(d, Shapes.or(part(d, 0, 0, 0, 16, 1.5, 16), part(d, 1, 1.5, 11.6, 15, 4.2, 15.4),
                    part(d, 1, 1.5, 7.8, 15, 6.7, 11.6), part(d, 1, 1.5, 4, 15, 9.2, 7.8), part(d, 0.5, 1.5, 0.15, 15.5, 9.8, 4.25),
                    part(d, 2.6, 9.8, 0.4, 13.4, 15.6, 2.6)));
        }
    }

    /** 一个长方体，坐标是人面对琴台时看到的（x 向右、z 朝着人），转到“放置时人面朝 facing”的方向上。 */
    private static VoxelShape part(Direction facing, double x0, double y0, double z0, double x1, double y1, double z1) {
        return switch (facing) {
            case SOUTH -> Block.box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
            case EAST -> Block.box(16 - z1, y0, x0, 16 - z0, y1, x1);
            case WEST -> Block.box(z0, y0, 16 - x1, z1, y1, 16 - x0);
            default -> Block.box(x0, y0, z0, x1, y1, z1);
        };
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    /** 六个面照旧能贴火把、拉杆、按钮：以前是整块方块，已经贴着的东西不能因为换了外形掉下来。 */
    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.block();
    }

    // ======================= 交互 =======================

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
            player.openMenu(be);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("fifteen_key_ensemble.music_box.hint_open").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("fifteen_key_ensemble.music_box.hint_redstone").withStyle(ChatFormatting.GRAY));
    }

    // ======================= 红石 =======================

    /** 与原版相同：有输入且正在输出脉冲时不更新 powered；否则 powered 跟随输入。 */
    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos fromPos, boolean moving) {
        if (level.isClientSide) {
            return;
        }
        boolean powered = level.hasNeighborSignal(pos);
        if (powered && state.getValue(POWERING)) {
            return;
        }
        if (powered != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        if (!state.getValue(POWERING)) {
            return 0;
        }
        return state.getValue(FACING).getCounterClockWise() == side ? 15 : 0;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return state.getSignal(level, pos, side);
    }

    /** 通知输出一侧的方块及其周围（强信号会穿过那个方块），开始和结束输出时都调用。 */
    static void updateOutput(Level level, BlockPos pos, BlockState state) {
        Direction right = state.getValue(FACING).getClockWise();
        BlockPos neighbor = pos.relative(right);
        Block self = state.getBlock();
        level.neighborChanged(neighbor, self, pos);
        level.updateNeighborsAtExceptFromFacing(neighbor, self, right.getOpposite());
    }

    // ======================= 移除 =======================

    /** 方块被换成别的（破坏、爆炸、被替换）：停止播放，掉出格子里和暂存区里的东西。只是状态变化时什么都不做。 */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel sl) {
                PlaybackServer.stop(sl, pos);
            }
            if (level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                Containers.dropContents(level, pos, be.inventory());
                Containers.dropContents(level, pos, be.staging()); // 暂存区里的乐器也掉出来
            }
            super.onRemove(state, level, pos, newState, moving);
            if (state.getValue(POWERING)) {
                updateOutput(level, pos, state);
            }
            return;
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    // ======================= 方块实体 =======================

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MusicBoxBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                            BlockEntityType<T> type) {
        if (level.isClientSide || type != MusicBoxRegistry.BLOCK_ENTITY.get()) {
            return null;
        }
        return (BlockEntityTicker<T>) (BlockEntityTicker<MusicBoxBlockEntity>) MusicBoxBlockEntity::serverTick;
    }
}
