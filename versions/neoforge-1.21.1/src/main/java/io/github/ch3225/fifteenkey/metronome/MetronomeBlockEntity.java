package io.github.ch3225.fifteenkey.metronome;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 合奏节拍器的方块实体：只存一个设置（演奏中是否也打拍子），并做红石沿检测和 running 状态核对。
 * 合奏本身（参加者、时间线）记在 {@link MetronomeServer}（服务端静态表，不随区块卸载消失），
 * 所以区块卸载期间合奏照常进行；重新加载后 running 状态在下一 tick 改对（同合奏音乐盒）。
 */
public class MetronomeBlockEntity extends BlockEntity {
    static final String KEY_CLICKS = "clicks";

    /** 演奏中也打拍子（默认只打预备拍）。 */
    private boolean clicksDuringPiece;
    /** 上一次看到的红石输入（不存档；构造时取方块状态的 POWERED，读档时一直有信号不会误触发）。 */
    private boolean oldPowered;

    public MetronomeBlockEntity(BlockPos pos, BlockState state) {
        super(MetronomeRegistry.BLOCK_ENTITY.get(), pos, state);
        oldPowered = state.getValue(MetronomeBlock.POWERED);
    }

    public boolean clicksDuringPiece() {
        return clicksDuringPiece;
    }

    void setClicksDuringPiece(boolean on) {
        clicksDuringPiece = on;
        setChanged();
    }

    /**
     * 服务端每 tick：running ← {@link MetronomeServer#isRunning}；红石输入从无到有（上升沿）= 开始 / 停止
     * （与右键相同，没有点击者，所以“附近没人”时没有提示）；输入消失只记下。
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, MetronomeBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        be.syncRunningState();
        boolean powered = be.getBlockState().getValue(MetronomeBlock.POWERED);
        if (powered && !be.oldPowered) {
            be.oldPowered = true;
            MetronomeServer.toggle(sl, pos, null);
        } else if (!powered) {
            be.oldPowered = false;
        }
    }

    /** 方块状态 running ← {@link MetronomeServer#isRunning}。 */
    void syncRunningState() {
        if (!(level instanceof ServerLevel sl) || isRemoved()) {
            return;
        }
        BlockState st = getBlockState();
        if (!st.is(MetronomeRegistry.BLOCK.get())) {
            return;
        }
        boolean running = MetronomeServer.isRunning(sl, worldPosition);
        if (st.getValue(MetronomeBlock.RUNNING) != running) {
            level.setBlock(worldPosition, st.setValue(MetronomeBlock.RUNNING, running), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean(KEY_CLICKS, clicksDuringPiece);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        clicksDuringPiece = tag.getBoolean(KEY_CLICKS);
    }
}
