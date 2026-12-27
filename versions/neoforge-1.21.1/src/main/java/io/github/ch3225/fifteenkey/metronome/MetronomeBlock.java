package io.github.ch3225.fifteenkey.metronome;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.item.Item;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 合奏节拍器方块 fifteen_key_ensemble:metronome。没有界面：
 * <ul>
 *   <li>右键（不潜行，哪只手都行）= 开始 / 停止合奏（{@link MetronomeServer#toggle}）；</li>
 *   <li>潜行右键 = 切换“演奏中也打拍子”（{@link MetronomeServer#toggleClicks}；手里拿着东西时由
 *       {@link MetronomeServer} 的右键方块事件处理，见那里）；</li>
 *   <li>红石上升沿 = 与右键相同的开始 / 停止（沿检测在 {@link MetronomeBlockEntity#serverTick}）。</li>
 * </ul>
 * 方块状态：facing（放置时玩家面朝的方向，模型正面朝向放置者）、powered（红石输入）、running（是否在运行，
 * 由方块实体每 tick 按 {@link MetronomeServer#isRunning} 核对，模型上摆锤偏向一侧、刻度上的指示灯亮）。
 */
public class MetronomeBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty RUNNING = BooleanProperty.create("running");
    /** 碰撞 / 选择框：底座和塔身的大致外形（不随朝向变化）。 */
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 15, 14);

    public static final MapCodec<MetronomeBlock> CODEC = simpleCodec(MetronomeBlock::new);

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    public MetronomeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false)
                .setValue(RUNNING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, RUNNING);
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

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    // ======================= 交互 =======================

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!level.isClientSide && level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (player.isShiftKeyDown()) {
                MetronomeServer.toggleClicks(sl, pos, sp);
            } else {
                MetronomeServer.toggle(sl, pos, sp);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("fifteen_key_ensemble.metronome.hint_ready").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("fifteen_key_ensemble.metronome.hint_use").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("fifteen_key_ensemble.metronome.hint_sneak").withStyle(ChatFormatting.GRAY));
    }

    // ======================= 红石 =======================

    /** powered 跟随红石输入（不输出信号）。 */
    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos fromPos, boolean moving) {
        if (level.isClientSide) {
            return;
        }
        boolean powered = level.hasNeighborSignal(pos);
        if (powered != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
        }
    }

    // ======================= 移除 =======================

    /** 方块被换成别的（破坏、爆炸、被替换）：它启动的合奏全部停止。区块卸载不走这里（合奏照常进行）。 */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            MetronomeServer.onRemoved(sl, pos);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    // ======================= 方块实体 =======================

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MetronomeBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                            BlockEntityType<T> type) {
        if (level.isClientSide || type != MetronomeRegistry.BLOCK_ENTITY.get()) {
            return null;
        }
        return (BlockEntityTicker<T>) (BlockEntityTicker<MetronomeBlockEntity>) MetronomeBlockEntity::serverTick;
    }
}
