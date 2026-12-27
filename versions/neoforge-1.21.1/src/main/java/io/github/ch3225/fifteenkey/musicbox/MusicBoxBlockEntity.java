package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import net.minecraft.core.HolderLookup;
import io.github.ch3225.fifteenkey.core.play.LeadIn;
import io.github.ch3225.fifteenkey.core.play.MeasureTicks;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.core.play.Speed;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.stage.StageModel;
import io.github.ch3225.fifteenkey.play.LegacySheetScores;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 合奏音乐盒的方块实体：19 个格子（{@link MusicBoxInventory}）、红石沿检测、开始 / 停止。
 *
 * <p>这里的 play / pause / stop / setLoop 只管这一个盒子；玩家操作和红石要带动周围的盒子，走 {@link MusicBoxSync}。</p>
 *
 * <p><b>是否在播放以 {@link PlaybackServer#isPlaying} 为准</b>，方块状态 {@code playing} 只是它的镜像：
 * 开始、停止、自然播完时立即更新，另外每个服务端 tick 核对一次（服务器重启后、区块重新加载后、
 * 区块没加载时播完的，都在下一次 tick 改对）。区块卸载时不停止播放（播放引擎照常计时）。</p>
 *
 * <p>红石（照抄 Music Maker 音乐盒 TileEntityMusicBox.tick 的语义）：见 {@link #serverTick}。</p>
 */
public class MusicBoxBlockEntity extends BlockEntity implements MenuProvider {
    /** 界面状态码（经 ContainerData 同步给客户端）。 */
    public static final int STATUS_NO_SCORE = 0;
    public static final int STATUS_NO_INSTRUMENT = 1;
    public static final int STATUS_STOPPED = 2;
    public static final int STATUS_PLAYING = 3;
    public static final int STATUS_UNREADABLE = 4;
    /** 已暂停（保留了位置，▶ 从那里继续）。 */
    public static final int STATUS_PAUSED = 5;
    /** 谱子格是空的、暂存区里还有乐器：要先取走它们才能放新的谱子。 */
    public static final int STATUS_STAGING = 6;

    /** 数据槽 1 的标志位：单曲循环、同步、谱子有弱起小节。 */
    public static final int DATA_FLAG_LOOP = 1;
    public static final int DATA_FLAG_SYNC = 2;
    public static final int DATA_FLAG_PICKUP = 4;
    /** 数据槽 1 的标志位：现在不能改速度（在播放、暂停着或停在了某一小节）。 */
    public static final int DATA_FLAG_TEMPO_LOCKED = 8;
    /**
     * 界面数据槽：0 = 状态码，1 = 开关标志位，2.. = 各声部的音量 | 开关（见 {@link #DATA_MIX_BASE}），
     * 然后两个 = 放到第几小节（从 0 起）、一共几小节（谱子读不出来时 0），最后两个 = 播放速度（见 {@link #DATA_TEMPO}）。
     */
    public static final int DATA_MIX_BASE = 2;
    public static final int DATA_MEASURE = DATA_MIX_BASE + MusicBoxRules.MAX_PARTS;
    public static final int DATA_MEASURES = DATA_MEASURE + 1;
    /** 数据槽：现在的开头速度（BPM）、谱子自己的开头速度（BPM）；没有读得出的谱子时都是 0。 */
    public static final int DATA_TEMPO = DATA_MEASURES + 1;
    public static final int DATA_TEMPO_DEFAULT = DATA_TEMPO + 1;
    public static final int DATA_COUNT = DATA_TEMPO_DEFAULT + 1;
    /** 数据槽里“声部开着”的标志位（低 8 位是音量百分数 0–100）。 */
    public static final int DATA_ON_FLAG = 0x100;

    /** 存档键：循环开关（只在开着时写）、暂停的位置（服务端 tick，只在暂停时写）。 */
    static final String KEY_LOOP = "loop";
    static final String KEY_PAUSED = "paused";
    /** 同步开关（只在开着时写）。 */
    static final String KEY_SYNC = "sync";
    /** 是在前面的空小节里暂停的（只在是的时候写）。 */
    static final String KEY_PAUSED_LEAD_IN = "pausedInLeadIn";
    /** 各声部音量（int 数组，只在有不是 100 的时候写）、关着的声部（位掩码，第 i 位 = 第 i+1 个声部，只在有关着的时候写）。 */
    static final String KEY_MIX_VOLUME = "mixVolume";
    static final String KEY_MIX_OFF = "mixOff";
    /** 存档键：播放速度（开头的 BPM；只在不是原速时写）。 */
    static final String KEY_TEMPO = "tempo";
    /** 只出现在发给客户端的数据里：琴台上要画的内容。 */
    private static final String KEY_SHOW = "show";

    /** 播完后向右侧输出红石信号的 tick 数（原版音乐盒 poweringAge &gt;= 10 时停）。 */
    static final int POWERING_TICKS = 10;
    /** 和同伴一起动作之后这么多 tick 内不理红石上升沿：同一个信号接到几个盒子时，后处理的盒子不能把大家又切回去。 */
    private static final int REDSTONE_MUTE_TICKS = 4;

    /** 开始的结果。 */
    public enum StartResult { STARTED, NO_SCORE, NO_INSTRUMENT, UNREADABLE }

    private final MusicBoxInventory inventory = new MusicBoxInventory(this);
    /** 暂存区：谱子被拿走后乐器搬到这里（存档）。 */
    private final MusicBoxStaging staging = new MusicBoxStaging(this);
    /** 各声部（第 i 个 = 第 i+1 个声部）的音量百分数和开关；属于这个盒子，不属于总谱（存档）。 */
    private final int[] volumes = new int[MusicBoxRules.MAX_PARTS];
    private final boolean[] enabled = new boolean[MusicBoxRules.MAX_PARTS];
    /** 上一次看到的红石输入（不存档；与原版相同，构造时取方块状态的 POWERED）。 */
    private boolean oldPowered;
    /** 输出脉冲已经持续的 tick 数（输出与否以方块状态 powering 为准）。 */
    private int poweringAge;
    /** 上一次开始因为读不出谱子失败；内容一变就清掉。 */
    private boolean unreadable;
    /** 开始播放时的格子内容；播放中内容与它不同就停止。 */
    private @Nullable NonNullList<ItemStack> playingContents;
    /** 单曲循环开关（存档）。开 = 播到结尾从头再来（没有“播完”，也就没有播完脉冲）；关 = 播完停下并输出脉冲。 */
    private boolean loop;
    /** 暂停时在一遍之内的位置（服务端 tick）；&lt; 0 = 没有暂停（停止状态从头开始）。存档。内容变了就清掉。 */
    private long pausedTicks = -1;
    /** 暂停时还没出第一个音（在空小节里）：继续 = 从头再来（带空小节）。只在 {@link #pausedTicks} ≥ 0 时有意义。存档。 */
    private boolean pausedInLeadIn;
    /** 谱子每小节从哪里开始；要用时才算（{@link #measures()}），内容变了作废。 */
    private @Nullable MeasureTicks measures;
    private boolean measuresKnown;
    /** 播放速度：开头的 BPM，0 = 谱子自己的速度（存档）。只能在停在开头时改；谱子拿走或换成另一首就回到 0。 */
    private int tempo;
    /** tempo 是对着哪一份谱子调的（没改过速度的原谱）。不存档：读档后第一个 tick 补上。 */
    private @Nullable Score tempoFor;
    /** 谱子自己的开头速度（BPM），和 measures 一起算、一起作废；没有读得出的谱子时 0。 */
    private int defaultBpm;
    /** 当前这次播放是节拍器合奏开始的（循环开关对它不起作用；暂停 / 停止 / 播完都会清掉）。不存档。 */
    private boolean ensembleRun;
    /** 同步开关（存档）：开 = 在这个盒子上的操作带动周围同一首曲子的盒子（{@link MusicBoxSync}）。 */
    private boolean sync;
    /** 到这个 game time（含）为止的红石上升沿忽略。不存档。 */
    private long redstoneMutedUntil = -1;
    /** 客户端：琴台上要画的谱子和乐器。 */
    private boolean shownScore;
    private List<Shown> shown = List.of();
    /** 服务端：上一次通知客户端的内容。 */
    private @Nullable CompoundTag sentShow;

    /** 界面数据，见 {@link #DATA_COUNT}。 */
    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            if (index == 0) {
                return status();
            }
            if (index == 1) {
                return (loop ? DATA_FLAG_LOOP : 0) | (sync ? DATA_FLAG_SYNC : 0)
                        | (measures() != null && measures().hasPickup() ? DATA_FLAG_PICKUP : 0)
                        | (tempoLocked() ? DATA_FLAG_TEMPO_LOCKED : 0);
            }
            if (index == DATA_MEASURE) {
                return measure();
            }
            if (index == DATA_MEASURES) {
                return measures() == null ? 0 : measures().count();
            }
            if (index == DATA_TEMPO) {
                measures(); // 内容变过就重算 defaultBpm
                return defaultBpm == 0 ? 0 : (tempo == 0 ? defaultBpm : tempo);
            }
            if (index == DATA_TEMPO_DEFAULT) {
                measures();
                return defaultBpm;
            }
            int part = index - DATA_MIX_BASE;
            return part >= 0 && part < volumes.length ? volumes[part] | (enabled[part] ? DATA_ON_FLAG : 0) : 0;
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    public MusicBoxBlockEntity(BlockPos pos, BlockState state) {
        super(MusicBoxRegistry.BLOCK_ENTITY.get(), pos, state);
        oldPowered = state.getValue(MusicBoxBlock.POWERED);
        java.util.Arrays.fill(volumes, PartMix.MAX_PERCENT);
        java.util.Arrays.fill(enabled, true);
    }

    public MusicBoxInventory inventory() {
        return inventory;
    }

    /** 暂存区（谱子拿走后搬进来的乐器；只能取出）。 */
    public MusicBoxStaging staging() {
        return staging;
    }

    // ======================= 各声部的音量 / 开关 =======================

    /** 第 part 个声部（从 0 起）的音量百分数 0–100。 */
    public int partVolume(int part) {
        return part >= 0 && part < volumes.length ? volumes[part] : PartMix.MAX_PERCENT;
    }

    /** 第 part 个声部（从 0 起）的开关。 */
    public boolean partEnabled(int part) {
        return part < 0 || part >= enabled.length || enabled[part];
    }

    /** 现在的混音设置（交给播放引擎）。 */
    public PartMix mix() {
        return new PartMix(volumes, enabled);
    }

    /**
     * 改第 part 个声部（从 0 起）的音量百分数（截到 0–100）。存档；正在播放时立刻通知引擎（之后的音用新值）。
     * 与声部有没有放乐器、谱子有没有这个声部无关（设置属于这个盒子）。
     */
    public void setPartVolume(int part, int percent) {
        if (part < 0 || part >= volumes.length) {
            return;
        }
        int v = Math.max(0, Math.min(PartMix.MAX_PERCENT, percent));
        if (volumes[part] != v) {
            volumes[part] = v;
            mixChanged();
        }
    }

    /** 开 / 关第 part 个声部（从 0 起）：关 = 这个声部不发声（播放中立刻生效）。 */
    public void setPartEnabled(int part, boolean on) {
        if (part < 0 || part >= enabled.length) {
            return;
        }
        if (enabled[part] != on) {
            enabled[part] = on;
            mixChanged();
        }
    }

    private void mixChanged() {
        setChanged();
        if (level instanceof ServerLevel sl && isPlaying()) {
            PlaybackServer.setMix(sl, worldPosition, mix());
        }
    }

    // ======================= 播放速度 =======================

    /** 现在的播放速度（开头的 BPM，0 = 原速）。 */
    public int tempo() {
        return tempo;
    }

    /** 现在不能改速度：在播放、暂停着、或者拖进度停在了某一小节。 */
    public boolean tempoLocked() {
        return isPlaying() || pausedTicks >= 0;
    }

    /** 改播放速度（0 = 原速）。只有停在开头时能改；值会被规整（{@link Speed#normalize}）。返回值 = 这次改成了（值确实变了）。 */
    public boolean setTempo(int bpm) {
        return level instanceof ServerLevel && !tempoLocked() && applyTempo(bpm);
    }

    /** 界面上的 − / +：direction &lt; 0 放慢，&gt; 0 加快；fine = 按住了 Shift。返回值同上。 */
    public boolean stepTempo(int direction, boolean fine) {
        if (!(level instanceof ServerLevel) || tempoLocked()) {
            return false;
        }
        Score stored = storedScore();
        return stored != null && applyTempo(Speed.step(stored, tempo, direction, fine));
    }

    /** 不看锁（被同伴带着开始时用）。 */
    private boolean applyTempo(int bpm) {
        Score stored = storedScore();
        int n = stored == null ? 0 : Speed.normalize(stored, bpm);
        if (n == tempo) {
            return false;
        }
        tempo = n;
        tempoFor = n == 0 ? null : stored;
        measuresKnown = false;
        setChanged();
        return true;
    }

    /** 读档后第一个 tick：记下存着的速度是对着哪份谱子调的，顺便把存档里的值规整好（谱子读不出来就回到原速）。 */
    private void resolveTempo() {
        Score s = storedScore();
        int n = s == null ? 0 : Speed.normalize(s, tempo);
        if (n != tempo) {
            tempo = n;
            measuresKnown = false;
            setChanged();
        }
        tempoFor = n == 0 ? null : s;
    }

    /** 暂存区里的东西变了（取走了乐器）：存档标脏。 */
    void onStagingChanged() {
        setChanged();
    }

    /**
     * 把没有对应声部的乐器格里的乐器搬进暂存区：谱子拿走 = 全部（用不到的格子），换成声部更少的谱 = 多出来的那些。
     * 暂存区没有空格（只可能是程序直接塞东西）时留在原地。静默搬动，调用方负责通知。返回有没有搬。
     */
    private boolean moveStrayInstrumentsToStaging() {
        int usable = MusicBoxRules.usableSlots(inventory.getItem(MusicBoxRules.SCORE_SLOT));
        boolean moved = false;
        for (int i = usable + 1; i <= MusicBoxRules.MAX_PARTS; i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.isEmpty() && staging.addQuiet(s)) {
                inventory.setQuiet(i, ItemStack.EMPTY);
                moved = true;
            }
        }
        return moved;
    }

    // ======================= 界面 =======================

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.fifteen_key_ensemble.music_box");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new MusicBoxMenu(id, playerInventory, inventory, staging, data,
                level == null ? ContainerLevelAccess.NULL : ContainerLevelAccess.create(level, worldPosition));
    }

    /** 界面状态码（服务端）。 */
    public int status() {
        if (isPlaying()) {
            return STATUS_PLAYING;
        }
        if (!MusicBoxRules.acceptsInScoreSlot(inventory.getItem(MusicBoxRules.SCORE_SLOT))) {
            return staging.isEmpty() ? STATUS_NO_SCORE : STATUS_STAGING;
        }
        if (!MusicBoxRules.hasSomethingToPlay(inventory)) {
            return STATUS_NO_INSTRUMENT;
        }
        if (pausedTicks >= 0) {
            return STATUS_PAUSED;
        }
        return unreadable ? STATUS_UNREADABLE : STATUS_STOPPED;
    }

    /** 单曲循环开关。 */
    public boolean isLoop() {
        return loop;
    }

    /** 同步开关。 */
    public boolean isSync() {
        return sync;
    }

    /** 改同步开关本身不改变任何播放。 */
    public void setSync(boolean value) {
        if (sync != value) {
            sync = value;
            setChanged();
        }
    }

    /** 暂停的位置（服务端 tick，一遍之内）；没有暂停时 −1。 */
    public long pausedTicks() {
        return pausedTicks;
    }

    /**
     * 格子内容变了（{@link MusicBoxInventory#setChanged}）：存档标脏；播放中或暂停中内容与开始时不同就停止
     * （暂停的位置也一并清掉：换了谱子或乐器，原来的位置不再有意义）。
     * 谱子拿走或换成另一首曲子时，播放速度回到原速。
     */
    void onInventoryChanged() {
        moveStrayInstrumentsToStaging(); // 谱子拿走 / 换成声部更少的：用不到的格子里的乐器进暂存区
        setChanged();
        unreadable = false;
        measuresKnown = false;
        if (playingContents != null && !inventory.matches(playingContents)) {
            stop();
        }
        // 谱子拿走或换成另一首：回到原速。比的是原谱的内容（物品上的数据会被补存改动，不能比它）。
        // 要放在上面那个判断之后：storedScore() 会补存谱子、让署名的谱子跟上曲库，不能让它影响“内容变没变”。
        if (tempo != 0 && level instanceof ServerLevel) {
            Score now = storedScore();
            if (now == null || tempoFor != null && !now.sameMusic(tempoFor)) {
                tempo = 0;
                tempoFor = null;
                measuresKnown = false;
            } else {
                tempoFor = now;
            }
        }
        syncShow();
    }

    // ======================= 播放 =======================

    public boolean isPlaying() {
        return level instanceof ServerLevel sl && PlaybackServer.isPlaying(sl, worldPosition);
    }

    /**
     * 播放按钮：在播放时什么都不做；已暂停就从暂停的位置继续；否则从头开始。按循环开关决定是否单曲循环。
     * 从头开始时前面留两个空小节（见 {@link #start()}）；继续播放不留，但在空小节里暂停的算从头开始。
     * 没有谱子、没有乐器、读不出来时什么都不做，返回原因。
     */
    public StartResult play() {
        if (isPlaying()) {
            return StartResult.STARTED;
        }
        boolean fromStart = pausedTicks < 0 || pausedInLeadIn;
        return startRun(fromStart ? 0 : pausedTicks, false, fromStart);
    }

    /** 暂停按钮：停掉声音并记下一遍之内的位置，播放 ▶ 从那里继续；没在播放时什么都不做。 */
    public void pause() {
        if (!(level instanceof ServerLevel sl) || !isPlaying()) {
            return;
        }
        pausedInLeadIn = PlaybackServer.elapsedTicks(sl, worldPosition) <= 0; // 还没出声（elapsed 不折回循环）
        long pos = PlaybackServer.pause(sl, worldPosition);
        pausedTicks = Math.max(0, pos);
        ensembleRun = false; // 暂停 = 离开节拍器的合奏（之后继续是单独的一次播放）
        setChanged();
        syncPlayingState();
    }

    // ----- 按小节的进度 -----

    private @Nullable MeasureTicks measures() {
        if (!measuresKnown && level instanceof ServerLevel) {
            measuresKnown = true;
            Score stored = storedScore();
            defaultBpm = stored == null ? 0 : Speed.defaultBpm(stored);
            measures = stored == null ? null : new MeasureTicks(Speed.apply(stored, tempo));
        }
        return measures;
    }

    /** 放到（或停在）第几小节，从 0 起。 */
    public int measure() {
        MeasureTicks m = measures();
        if (m == null) {
            return 0;
        }
        return m.at(level instanceof ServerLevel sl && isPlaying() ? PlaybackServer.positionTicks(sl, worldPosition) : pausedTicks);
    }

    /**
     * 跳到第 measure 小节（从 0 起）的开头。正在播放就从那里接着放；没在播放就停在那里，播放 ▶ 从那里开始
     * （第一小节 = 停止状态，播放时照常先留两个空小节）。节拍器带起来的播放跳了之后就是单独的一次播放。
     */
    public void seek(int measure) {
        MeasureTicks m = measures();
        if (m == null || !MusicBoxRules.hasSomethingToPlay(inventory)) {
            return;
        }
        int to = Math.max(0, Math.min(m.count() - 1, measure));
        if (isPlaying()) {
            startRun(m.start(to), false, false);
        } else if (to == 0) {
            stop();
        } else {
            pausedTicks = m.start(to);
            pausedInLeadIn = false;
            playingContents = inventory.snapshot();
            setChanged();
        }
    }

    /** 循环按钮：开 = 单曲循环（播放中立刻生效，不打断声音；关 = 把当前这一遍放完）。节拍器合奏开始的那次播放不受影响。 */
    public void setLoop(boolean value) {
        if (loop == value) {
            return;
        }
        loop = value;
        setChanged();
        if (!ensembleRun && level instanceof ServerLevel sl && isPlaying()) {
            PlaybackServer.setLoop(sl, worldPosition, value);
        }
    }

    /**
     * 从头开始：第 i 格的乐器演奏第 i 个声部（空格不演奏）。总谱按物品上存的 id 播放（必要时先存储），
     * 原版乐谱换算成临时总谱。没有谱子、没有乐器、读不出来时什么都不做，返回原因。按循环开关决定是否单曲循环；清掉暂停的位置。
     */
    public StartResult start() {
        return startRun(0, false, true);
    }

    /**
     * 节拍器合奏用：从指定进度开始（负数 = 再过这么多 tick 才起奏，见
     * {@link PlaybackServer#start(ServerLevel, BlockPos, java.util.UUID, int[], Runnable, long)}）。
     * <b>不循环</b>（循环开关对节拍器开始的这次播放不起作用，之后切换开关也不影响它）；
     * 在盒子的界面里暂停 = 离开这场合奏（节拍器认人靠引擎的播放编号，暂停后没在播放，自然不再算参加者）。
     * 方块状态立刻显示“在播放”，之后的停止、播完、红石脉冲与平常相同。
     */
    public StartResult start(long startTicks) {
        return startRun(startTicks, true, false);
    }

    /**
     * 自己从头开始时的起始进度：前面两个空小节（{@link LeadIn}，决策 #66；总谱开头的速度和拍号，弱起曲减去弱起）。
     * 空小节只在第一遍前面（循环折回不经过负数）。读不出总谱时 0（随后开始会失败）。
     */
    private static long emptyMeasureStart(@Nullable Score score) {
        return score == null ? 0 : -LeadIn.serverTicks(score);
    }

    /** 改成这个盒子的播放速度的那一份；null 照样是 null。 */
    private @Nullable Score atTempo(@Nullable Score score) {
        return score == null ? null : Speed.apply(score, tempo);
    }

    /** emptyMeasure = true 时忽略 startTicks，按 {@link #emptyMeasureStart} 开始。 */
    private StartResult startRun(long startTicks, boolean ensemble, boolean emptyMeasure) {
        if (!(level instanceof ServerLevel sl)) {
            return StartResult.NO_SCORE;
        }
        ItemStack score = inventory.getItem(MusicBoxRules.SCORE_SLOT);
        if (!MusicBoxRules.acceptsInScoreSlot(score)) {
            return StartResult.NO_SCORE;
        }
        if (MusicBoxRules.isScore(score)) {
            // 还没存储的（合成后没进过背包）先存；署了名的在这里跟上曲库里的新版本。会改物品 NBT，所以要在数乐器之前
            ScoreItem.ensureStored(score, sl.getServer());
            setChanged();
        }
        int[] ins = MusicBoxRules.instrumentsOfParts(inventory);
        if (!MusicBoxRules.hasSomethingToPlay(inventory)) {
            return StartResult.NO_INSTRUMENT;
        }
        Runnable onEnd = completion(sl, worldPosition);
        boolean looping = loop && !ensemble;
        boolean ok;
        if (MusicBoxRules.isScore(score)) {
            CompoundTag tag = ItemNbt.get(score); // ensureStored 之后读
            ok = false;
            if (tag != null && tag.hasUUID(ScoreItem.KEY_ID)) {
                UUID id = tag.getUUID(ScoreItem.KEY_ID);
                long at = emptyMeasure ? emptyMeasureStart(atTempo(ScoreStorage.get(sl.getServer()).load(id))) : startTicks;
                ok = PlaybackServer.start(sl, worldPosition, id, ins, onEnd, at, looping, mix(), tempo);
            }
        } else {
            LegacySheetScores.Result r = LegacySheetScores.fromSheet(score, sl.getServer());
            ok = r != null && PlaybackServer.start(sl, worldPosition, r.id(), ins, onEnd,
                    emptyMeasure ? emptyMeasureStart(atTempo(r.score())) : startTicks, looping, mix(), tempo);
        }
        if (!ok) {
            unreadable = true;
            pausedTicks = -1;
            return StartResult.UNREADABLE;
        }
        unreadable = false;
        pausedTicks = -1;
        ensembleRun = ensemble;
        playingContents = inventory.snapshot();
        syncPlayingState();
        return StartResult.STARTED;
    }

    /**
     * 被同伴带动开始：循环开关和播放速度改成和它一样，从它的进度起播（原来在别处播放或暂停的都改到这里）。
     * 它的进度是照它的速度算的服务端 tick，速度一样才对得上；反正要从头接管这次播放，所以不看速度锁没锁。
     */
    void startAlong(long startTicks, boolean looping, int tempo) {
        setLoop(looping);
        applyTempo(tempo);
        startRun(startTicks, false, false);
    }

    /** 刚和同伴一起动作过：短时间内不理红石上升沿。 */
    void muteRedstone() {
        if (level != null) {
            redstoneMutedUntil = level.getGameTime() + REDSTONE_MUTE_TICKS;
        }
    }

    /** 有能播放的内容（谱子 + 至少一件能用的乐器）且没在播放：节拍器开始时会带上它。 */
    public boolean readyForEnsemble() {
        return !isPlaying() && MusicBoxRules.acceptsInScoreSlot(inventory.getItem(MusicBoxRules.SCORE_SLOT))
                && MusicBoxRules.hasSomethingToPlay(inventory);
    }

    /** 这个盒子开始时会播的总谱，已经是这个盒子的播放速度（节拍器取它的速度和拍号作预备拍）。读不出来时 null。 */
    public @Nullable Score scoreForEnsemble() {
        return atTempo(storedScore());
    }

    /**
     * 谱子格里的总谱，没改过速度的原谱（认是不是同一首曲子用它）：总谱按物品上的 id 从存储读，原版乐谱换算成临时总谱。
     * 读不出来时 null。
     */
    @Nullable Score storedScore() {
        if (!(level instanceof ServerLevel sl)) {
            return null;
        }
        ItemStack score = inventory.getItem(MusicBoxRules.SCORE_SLOT);
        if (MusicBoxRules.isScore(score)) {
            ScoreItem.ensureStored(score, sl.getServer());
            setChanged();
            CompoundTag tag = ItemNbt.get(score); // ensureStored 之后读
            return tag != null && tag.hasUUID(ScoreItem.KEY_ID) ? ScoreStorage.get(sl.getServer()).load(tag.getUUID(ScoreItem.KEY_ID)) : null;
        }
        if (MusicBoxRules.acceptsInScoreSlot(score)) {
            LegacySheetScores.Result r = LegacySheetScores.fromSheet(score, sl.getServer());
            return r == null ? null : r.score();
        }
        return null;
    }

    /** 停止：声音停掉，回到开头（清掉暂停的位置）。什么都没在播放、没有暂停时什么都不做。 */
    public void stop() {
        playingContents = null;
        if (pausedTicks >= 0) {
            pausedTicks = -1;
            setChanged();
        }
        ensembleRun = false;
        if (level instanceof ServerLevel sl) {
            PlaybackServer.stop(sl, worldPosition);
        }
        syncPlayingState();
    }

    /**
     * 自然播完的回调：只拿维度和位置，不拿方块实体本身（区块卸载再加载后方块实体是新对象）。
     * 位置没加载时什么都不做（不把区块加载回来），之后的 tick 会把 playing 状态改对。
     */
    private static Runnable completion(ServerLevel level, BlockPos pos) {
        BlockPos p = pos.immutable();
        return () -> {
            if (level.isLoaded(p) && level.getBlockEntity(p) instanceof MusicBoxBlockEntity be) {
                be.onPieceEnded();
            }
        };
    }

    /** 自然播完：与原版 musicOver 相同，向右侧输出 10 tick 的红石信号。 */
    void onPieceEnded() {
        playingContents = null;
        ensembleRun = false;
        if (level == null || isRemoved()) {
            return;
        }
        poweringAge = 0;
        BlockState st = getBlockState().setValue(MusicBoxBlock.POWERING, true).setValue(MusicBoxBlock.PLAYING, false);
        level.setBlock(worldPosition, st, Block.UPDATE_ALL);
        MusicBoxBlock.updateOutput(level, worldPosition, st);
    }

    /** 方块状态 playing ← {@link PlaybackServer#isPlaying}。 */
    void syncPlayingState() {
        if (level == null || level.isClientSide || isRemoved()) {
            return;
        }
        BlockState st = getBlockState();
        if (!st.is(MusicBoxRegistry.BLOCK.get())) {
            return;
        }
        boolean playing = isPlaying();
        if (!playing && pausedTicks < 0) {
            playingContents = null; // 暂停中要留着开始时的内容：内容变了才知道暂停的位置作废
            ensembleRun = false;
        }
        if (st.getValue(MusicBoxBlock.PLAYING) != playing) {
            level.setBlock(worldPosition, st.setValue(MusicBoxBlock.PLAYING, playing), Block.UPDATE_CLIENTS);
        }
    }

    // ======================= 红石 =======================

    /**
     * 服务端每 tick（顺序照抄原版 TileEntityMusicBox.tick）：
     * <ol>
     *   <li>（新增）方块状态 playing 与播放引擎核对；读档后的第一次还要把播放速度对上谱子。</li>
     *   <li>正在输出脉冲：满 10 tick 就关掉并结束本 tick，否则计数 +1。</li>
     *   <li>没有可以播放的（没谱子或没乐器）：结束本 tick——<b>也不更新“上一次的红石输入”</b>，
     *       所以有信号时放进东西，下一 tick 就会当作上升沿开始（原版如此）。</li>
     *   <li>输入从无到有（上升沿）：在播放就暂停，否则播放（{@link MusicBoxSync#playPause}，停止只在界面里）；
     *       刚被同伴带动过的几 tick 内只记下。输入消失只记下，不做别的。</li>
     * </ol>
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, MusicBoxBlockEntity be) {
        be.syncPlayingState();
        if (be.tempo != 0 && be.tempoFor == null) {
            be.resolveTempo();
        }
        state = be.getBlockState();
        if (state.getValue(MusicBoxBlock.POWERING)) {
            if (be.poweringAge >= POWERING_TICKS) {
                be.stopPowering();
                return;
            }
            be.poweringAge++;
        }
        if (!MusicBoxRules.hasSomethingToPlay(be.inventory)) {
            return;
        }
        if (state.getValue(MusicBoxBlock.POWERED)) {
            if (!be.oldPowered) {
                be.oldPowered = true; // 忽略时也要记下，否则过了忽略期会补触发
                if (level.getGameTime() > be.redstoneMutedUntil) {
                    be.poweringAge = 0;
                    MusicBoxSync.playPause(be);
                }
            }
        } else {
            be.oldPowered = false;
        }
    }

    private void stopPowering() {
        poweringAge = 0;
        if (level == null) {
            return;
        }
        BlockState st = getBlockState().setValue(MusicBoxBlock.POWERING, false);
        level.setBlock(worldPosition, st, Block.UPDATE_ALL);
        MusicBoxBlock.updateOutput(level, worldPosition, st);
    }

    // ======================= 给客户端看的内容（琴台上的谱子和乐器） =======================

    /** 琴台上画的一件乐器：第 part 个声部（从 0 起）格子里的物品。 */
    public record Shown(int part, ItemStack stack) {
    }

    /** 客户端：谱子格里有没有能演奏的谱子。 */
    public boolean showsScore() {
        return shownScore;
    }

    /** 客户端：放着的乐器，按声部顺序，最多 {@link StageModel#MAX_ITEMS} 件。 */
    public List<Shown> shown() {
        return shown;
    }

    private CompoundTag showTag(HolderLookup.Provider registries) {
        ItemStack score = inventory.getItem(MusicBoxRules.SCORE_SLOT);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("score", MusicBoxRules.acceptsInScoreSlot(score));
        ListTag list = new ListTag();
        int usable = MusicBoxRules.usableSlots(score);
        for (int i = 1; i <= usable && list.size() < StageModel.MAX_ITEMS; i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.isEmpty()) {
                CompoundTag e = new CompoundTag();
                e.putInt("part", i - 1);
                e.put("item", s.copyWithCount(1).save(registries));
                list.add(e);
            }
        }
        tag.put("items", list);
        return tag;
    }

    private void readShow(CompoundTag tag, HolderLookup.Provider registries) {
        shownScore = tag.getBoolean("score");
        List<Shown> out = new ArrayList<>();
        ListTag list = tag.getList("items", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            ItemStack s = ItemStack.parseOptional(registries, e.getCompound("item"));
            if (!s.isEmpty()) {
                out.add(new Shown(e.getInt("part"), s));
            }
        }
        shown = List.copyOf(out);
    }

    /** 服务端：琴台上看得到的东西变了就通知附近的客户端。 */
    private void syncShow() {
        if (!(level instanceof ServerLevel)) {
            return;
        }
        CompoundTag tag = showTag(level.registryAccess());
        if (!tag.equals(sentShow)) {
            sentShow = tag;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** 区块发给客户端时、内容变了时带上的数据：只有画琴台要用的，不含整份存档内容。 */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put(KEY_SHOW, showTag(registries));
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ======================= 存档 =======================

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        inventory.save(tag, registries);
        staging.save(tag, registries);
        if (loop) {
            tag.putBoolean(KEY_LOOP, true);
        }
        if (sync) {
            tag.putBoolean(KEY_SYNC, true);
        }
        boolean customVolume = false;
        int offMask = 0;
        for (int i = 0; i < volumes.length; i++) {
            customVolume |= volumes[i] != PartMix.MAX_PERCENT;
            offMask |= enabled[i] ? 0 : 1 << i;
        }
        if (customVolume) {
            tag.putIntArray(KEY_MIX_VOLUME, volumes.clone());
        }
        if (offMask != 0) {
            tag.putInt(KEY_MIX_OFF, offMask);
        }
        if (tempo != 0) {
            tag.putInt(KEY_TEMPO, tempo);
        }
        if (pausedTicks >= 0) {
            tag.putLong(KEY_PAUSED, pausedTicks);
            if (pausedInLeadIn) {
                tag.putBoolean(KEY_PAUSED_LEAD_IN, true);
            }
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(KEY_SHOW, Tag.TAG_COMPOUND)) { // 服务端发来的，不是存档
            readShow(tag.getCompound(KEY_SHOW), registries);
            return;
        }
        inventory.load(tag, registries);
        staging.load(tag, registries);
        measuresKnown = false;
        // 旧存档：没有对应声部的格子里还留着乐器（原来的“红色格子”）→ 搬进暂存区
        moveStrayInstrumentsToStaging();
        loop = tag.getBoolean(KEY_LOOP);
        sync = tag.getBoolean(KEY_SYNC);
        tempo = Math.max(0, tag.getInt(KEY_TEMPO));
        tempoFor = null;
        java.util.Arrays.fill(volumes, PartMix.MAX_PERCENT);
        java.util.Arrays.fill(enabled, true);
        if (tag.contains(KEY_MIX_VOLUME, Tag.TAG_INT_ARRAY)) {
            int[] saved = tag.getIntArray(KEY_MIX_VOLUME);
            for (int i = 0; i < Math.min(saved.length, volumes.length); i++) {
                volumes[i] = Math.max(0, Math.min(PartMix.MAX_PERCENT, saved[i]));
            }
        }
        int offMask = tag.getInt(KEY_MIX_OFF);
        for (int i = 0; i < enabled.length; i++) {
            enabled[i] = (offMask & (1 << i)) == 0;
        }
        pausedTicks = tag.contains(KEY_PAUSED, Tag.TAG_LONG) ? Math.max(-1, tag.getLong(KEY_PAUSED)) : -1;
        pausedInLeadIn = tag.getBoolean(KEY_PAUSED_LEAD_IN);
        if (pausedTicks >= 0 && !MusicBoxRules.hasSomethingToPlay(inventory)) {
            pausedTicks = -1; // 存档里内容已经不能播放：暂停的位置作废
        }
        // 暂停中：记下当前内容，之后内容变了才知道位置作废
        playingContents = pausedTicks >= 0 ? inventory.snapshot() : null;
        ensembleRun = false;
    }
}
