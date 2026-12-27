package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.core.play.PartMix;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/**
 * 合奏音乐盒的界面（两端）。
 *
 * <p>格子编号：0 谱子格；1..18 乐器格（第 i 格 = 第 i 个声部）；19..45 玩家背包；46..54 快捷栏；55..72 暂存区（{@link #STAGING_START}，只能取出）。
 * 数据槽 0 = 状态码（{@link MusicBoxBlockEntity} 的 STATUS_*），1 = 开关标志位（{@link MusicBoxBlockEntity#DATA_FLAG_LOOP} / {@link MusicBoxBlockEntity#DATA_FLAG_SYNC}），2..19 = 第 1..18 个声部的 音量百分数 | 开关标志
 * （{@link MusicBoxBlockEntity#DATA_ON_FLAG}），然后两个 = 放到第几小节、一共几小节，最后两个 = 现在的速度、谱子自己的速度（开头的 BPM）。
 * 按钮：0 播放（暂停中从暂停的位置继续）、1 暂停、2 停止（回到开头）、3 循环开关（开 = 单曲循环）、4 同步开关、5 填充乐器、
 * 6 / 7 速度 − / +、8 / 9 按住 Shift 的速度 − / +（一格 1）、10 回到原速。
 * 0–3 和 6–10 经 {@link MusicBoxSync}，开着同步时带动周围的盒子；4 只改开关本身。
 * 5 和两个下拉列表（{@link MusicBoxNetwork.PickPreset}、{@link MusicBoxNetwork.PickInstrument}）只对创造模式的玩家有效。
 * 各声部的音量 / 开关不走容器按钮（按钮编号只有一个字节，装不下音量），走 {@link MusicBoxNetwork.SetMix}，服务端落到 {@link #applyMix}。
 * 拖进度条走 {@link MusicBoxNetwork.Seek}，服务端落到 {@link #seek}，同步时带动周围的盒子。
 * 红石上升沿是播放 / 暂停切换（{@link MusicBoxSync#playPause}），不经这里。</p>
 *
 * <p>布局（GUI 像素，相对界面左上角；界面 304×224，GUI 320×240 也放得下）：
 * 标题 y=6（右边是页码）；谱子格 (8,18)、它的 ▾ x={@link #SCORE_PICK_X}、五个控制按钮 20×20（x={@link #BUTTON_X} 起，间隔 22，y=17）、
 * 填充乐器按钮 x={@link #FILL_X}；状态文字 (8,41)，它右边是进度条 x={@link #PROGRESS_X}，小节数写在进度条右上方；
 * 速度控件 [−] ♩ = N [+] 在按钮那一行的最右边、小节数的上面（x={@link #TEMPO_MINUS_X} 起，y={@link #TEMPO_Y}）；
 * 声部行区 y=54 起，每页 {@link #PAGE_ROWS} 行、每行 18 高：声部号和名字 x=8、乐器格 x={@link #INSTRUMENT_X}、
 * 它的 ▾ x={@link #INSTRUMENT_PICK_X}、音量滑条 x={@link #SLIDER_X}、开关 x={@link #SWITCH_X}、右边是页条。声部多于一页时分页（滚轮 / 点页条翻页）：
 * 乐器格是菜单格，1.20.1 里 {@code Slot.x/y} 是 final，不能随滚动移动，所以第 p 个声部固定在第 (p−1)/4 页的第 (p−1)%4 行，
 * 翻页 = 换哪一页的格子显示（{@link InstrumentSlot#isActive}）。
 * “物品栏” y=130，背包 y=142，快捷栏 y=200；暂存区在右边与背包同高，6 列 3 行（x=186 起）。</p>
 */
public class MusicBoxMenu extends AbstractContainerMenu {
    /** 容器按钮编号（客户端点按钮 → 服务端 {@link #clickMenuButton}）。 */
    public static final int BUTTON_PLAY = 0;
    public static final int BUTTON_PAUSE = 1;
    public static final int BUTTON_STOP = 2;
    public static final int BUTTON_LOOP = 3;
    public static final int BUTTON_SYNC = 4;
    public static final int BUTTON_FILL = 5;
    public static final int BUTTON_TEMPO_DOWN = 6;
    public static final int BUTTON_TEMPO_UP = 7;
    public static final int BUTTON_TEMPO_DOWN_FINE = 8;
    public static final int BUTTON_TEMPO_UP_FINE = 9;
    public static final int BUTTON_TEMPO_RESET = 10;

    public static final int IMAGE_WIDTH = 304;
    public static final int IMAGE_HEIGHT = 224;
    public static final int SCORE_X = 8;
    public static final int SCORE_Y = 18;
    /** 第一个控制按钮的位置；五个按钮 20×20，横向间隔 {@link #BUTTON_STEP}（播放、暂停、停止、循环、同步）。 */
    public static final int BUTTON_X = 37;
    public static final int BUTTON_Y = 17;
    public static final int BUTTON_STEP = 22;
    public static final int BUTTON_COUNT = 5;
    /** 下拉列表的 ▾ 宽度、谱子格的 ▾、填充乐器按钮。 */
    public static final int PICK_W = 9;
    public static final int SCORE_PICK_X = 26;
    public static final int FILL_X = 151;
    /** 状态文字：按钮行下面一行，从左边距起、整行宽。 */
    public static final int STATUS_X = 8;
    public static final int STATUS_Y = 41;
    /** 进度条：和状态文字同一行，到右边距为止；小节数右对齐写在它上面。 */
    public static final int PROGRESS_X = 104;
    public static final int PROGRESS_Y = 40;
    public static final int PROGRESS_W = IMAGE_WIDTH - 8 - PROGRESS_X;
    public static final int PROGRESS_H = 10;
    public static final int MEASURE_Y = 28;
    /** 速度控件（按钮那一行的最右边，小节数的上面）：[−] ♩ = N [+]，右端对齐到 TEMPO_RIGHT。 */
    public static final int TEMPO_RIGHT = IMAGE_WIDTH - 8;
    public static final int TEMPO_Y = 15;
    /** − 和 + 是 11×11。 */
    public static final int TEMPO_BUTTON = 11;
    /** 中间的文字区（放得下“♩ = 600”），文字在里面居中。 */
    public static final int TEMPO_LABEL_W = 46;
    public static final int TEMPO_GAP = 2;
    public static final int TEMPO_PLUS_X = TEMPO_RIGHT - TEMPO_BUTTON;
    public static final int TEMPO_LABEL_X = TEMPO_PLUS_X - TEMPO_GAP - TEMPO_LABEL_W;
    public static final int TEMPO_MINUS_X = TEMPO_LABEL_X - TEMPO_GAP - TEMPO_BUTTON;
    /** 声部行区：第一行的上沿、每页行数、行高。 */
    public static final int ROWS_Y = 54;
    public static final int PAGE_ROWS = 4;
    public static final int ROW_STEP = 18;
    /** 行里各部件的 x：乐器格（16×16）、音量滑条（宽 {@link #SLIDER_W}）、开关（宽 {@link #SWITCH_W}）；页条在最右。 */
    public static final int INSTRUMENT_X = 96;
    public static final int INSTRUMENT_PICK_X = 114;
    public static final int SLIDER_X = 125;
    public static final int SLIDER_W = 91;
    public static final int SWITCH_X = 222;
    public static final int SWITCH_W = 28;
    public static final int WIDGET_H = 14;
    public static final int PAGEBAR_X = 290;
    public static final int PAGEBAR_W = 6;
    public static final int INVENTORY_LABEL_Y = 130;
    public static final int INVENTORY_Y = 142;
    /** 暂存区：6 列 3 行，与背包同高，标签与“物品栏”同一行。 */
    public static final int STAGING_X = 186;
    public static final int STAGING_COLUMNS = 6;

    public static final int BOX_SLOTS = MusicBoxRules.SLOT_COUNT;
    public static final int INV_START = BOX_SLOTS;
    public static final int HOTBAR_START = INV_START + 27;
    /** 玩家背包 + 快捷栏的结束（不含）；之后是暂存区。 */
    public static final int SLOTS_END = HOTBAR_START + 9;
    public static final int STAGING_START = SLOTS_END;
    public static final int STAGING_END = STAGING_START + MusicBoxStaging.SIZE;

    private final Container box;
    private final Container staging;
    private final ContainerData data;
    private final ContainerLevelAccess access;
    /** 当前显示第几页的声部行（从 0 起）。只在客户端有意义（决定哪些乐器格显示）；服务端不看它。 */
    private int page;

    /** 客户端（MenuType 工厂）。 */
    public MusicBoxMenu(int id, Inventory playerInventory) {
        this(id, playerInventory, new SimpleContainer(BOX_SLOTS), new SimpleContainer(MusicBoxStaging.SIZE),
                new SimpleContainerData(MusicBoxBlockEntity.DATA_COUNT), ContainerLevelAccess.NULL);
    }

    public MusicBoxMenu(int id, Inventory playerInventory, Container box, Container staging, ContainerData data,
                        ContainerLevelAccess access) {
        super(MusicBoxRegistry.MENU.get(), id);
        checkContainerSize(box, BOX_SLOTS);
        checkContainerSize(staging, MusicBoxStaging.SIZE);
        checkContainerDataCount(data, MusicBoxBlockEntity.DATA_COUNT);
        this.box = box;
        this.staging = staging;
        this.data = data;
        this.access = access;
        addSlot(new ScoreSlot(this, box, SCORE_X, SCORE_Y));
        for (int i = 1; i <= MusicBoxRules.MAX_PARTS; i++) {
            addSlot(new InstrumentSlot(this, box, i, INSTRUMENT_X, rowY(i) + 1));
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                addSlot(new Slot(playerInventory, c + r * 9 + 9, 8 + c * 18, INVENTORY_Y + r * 18));
            }
        }
        for (int c = 0; c < 9; c++) {
            addSlot(new Slot(playerInventory, c, 8 + c * 18, INVENTORY_Y + 58));
        }
        for (int i = 0; i < MusicBoxStaging.SIZE; i++) {
            addSlot(new StagingSlot(staging, i, STAGING_X + (i % STAGING_COLUMNS) * 18, INVENTORY_Y + (i / STAGING_COLUMNS) * 18));
        }
        addDataSlots(data);
    }

    /** 第 part 个声部（从 1 起）的行的上沿 y（在它所在的页里的第 (part−1)%4 行）。 */
    public static int rowY(int part) {
        return ROWS_Y + ((part - 1) % PAGE_ROWS) * ROW_STEP;
    }

    /** 第 part 个声部（从 1 起）在第几页（从 0 起）。 */
    public static int pageOf(int part) {
        return (part - 1) / PAGE_ROWS;
    }

    /** 第 slot 格（0 = 谱子，1..18 = 乐器）里的物品。 */
    public ItemStack boxItem(int slot) {
        return box.getItem(slot);
    }

    /** 有空着的声部可以填上默认乐器。 */
    public boolean canFill() {
        return MusicBoxRules.canFill(box);
    }

    /** 谱子格里的物品。 */
    public ItemStack scoreStack() {
        return box.getItem(MusicBoxRules.SCORE_SLOT);
    }

    /** 能用的乐器格数（按谱子格里的物品算，两端相同）。 */
    public int usableSlots() {
        return MusicBoxRules.usableSlots(scoreStack());
    }

    public int status() {
        return data.get(0);
    }

    /** 循环开关（经数据槽 1 同步）。 */
    public boolean loop() {
        return (data.get(1) & MusicBoxBlockEntity.DATA_FLAG_LOOP) != 0;
    }

    /** 同步开关（经数据槽 1 同步）。 */
    public boolean sync() {
        return (data.get(1) & MusicBoxBlockEntity.DATA_FLAG_SYNC) != 0;
    }

    /** 放到第几小节（从 0 起），经数据槽同步。 */
    public int measure() {
        return data.get(MusicBoxBlockEntity.DATA_MEASURE);
    }

    /** 一共几小节；没有谱子或读不出来时 0。 */
    public int measureCount() {
        return data.get(MusicBoxBlockEntity.DATA_MEASURES);
    }

    /** 现在的播放速度（开头的 BPM；没改过时就是谱子自己的），经数据槽同步。 */
    public int tempo() {
        return data.get(MusicBoxBlockEntity.DATA_TEMPO);
    }

    /** 谱子自己的开头速度（BPM）；没有谱子或读不出来时 0。 */
    public int tempoDefault() {
        return data.get(MusicBoxBlockEntity.DATA_TEMPO_DEFAULT);
    }

    /** 现在不能改速度（在播放、暂停着或停在了某一小节）。 */
    public boolean tempoLocked() {
        return (data.get(1) & MusicBoxBlockEntity.DATA_FLAG_TEMPO_LOCKED) != 0;
    }

    /** 有读得出的谱子，速度控件才有意义。 */
    public boolean hasTempo() {
        return tempoDefault() > 0;
    }

    /** 第 measure 小节（从 0 起）写给人看的编号：有弱起时弱起是第 0 小节，与编辑器相同。 */
    public int measureNumber(int measure) {
        return (data.get(1) & MusicBoxBlockEntity.DATA_FLAG_PICKUP) != 0 ? measure : measure + 1;
    }

    /** 有东西可放、能拖进度。 */
    public boolean canSeek() {
        int s = status();
        return measureCount() > 1 && (s == MusicBoxBlockEntity.STATUS_PLAYING || s == MusicBoxBlockEntity.STATUS_PAUSED
                || s == MusicBoxBlockEntity.STATUS_STOPPED);
    }

    /** 暂存区是空的（两端各看自己的那份，客户端靠格子同步包）。 */
    public boolean stagingEmpty() {
        return staging.isEmpty();
    }

    /** 第 part 个声部（从 1 起）的音量百分数（数据槽同步来的）。 */
    public int partVolume(int part) {
        return partData(part) & 0xFF;
    }

    /** 第 part 个声部（从 1 起）的开关。 */
    public boolean partEnabled(int part) {
        return (partData(part) & MusicBoxBlockEntity.DATA_ON_FLAG) != 0;
    }

    private int partData(int part) {
        return part >= 1 && part <= MusicBoxRules.MAX_PARTS ? data.get(MusicBoxBlockEntity.DATA_MIX_BASE + part - 1) : 0;
    }

    // ----- 分页（客户端） -----

    /** 声部行一共几页（至少 1）：按能用的格子数，加上还留着东西的格子。 */
    public int pageCount() {
        int last = usableSlots();
        for (int i = MusicBoxRules.MAX_PARTS; i > last; i--) {
            if (box.getItem(i).isEmpty()) {
                continue;
            }
            last = i;
            break;
        }
        return Math.max(1, (last + PAGE_ROWS - 1) / PAGE_ROWS);
    }

    public int page() {
        return Math.max(0, Math.min(page, pageCount() - 1));
    }

    public void setPage(int newPage) {
        page = Math.max(0, Math.min(newPage, pageCount() - 1));
    }

    // ----- 服务端动作 -----

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < BUTTON_PLAY || id > BUTTON_TEMPO_RESET) {
            return false;
        }
        if (id == BUTTON_FILL) {
            creativeAction(player, MusicBoxCreative::fill);
            return true;
        }
        access.execute((level, pos) -> {
            if (level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                switch (id) {
                    case BUTTON_PLAY -> {
                        MusicBoxSync.play(be);
                        if (be.isPlaying() && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                            io.github.ch3225.fifteenkey.advance.Achievements.award(sp,
                                    io.github.ch3225.fifteenkey.advance.Achievements.MUSIC_BOX_PLAY);
                        }
                    }
                    case BUTTON_PAUSE -> MusicBoxSync.pause(be);
                    case BUTTON_STOP -> MusicBoxSync.stop(be);
                    case BUTTON_LOOP -> MusicBoxSync.setLoop(be, !be.isLoop());
                    case BUTTON_SYNC -> be.setSync(!be.isSync());
                    case BUTTON_TEMPO_DOWN -> MusicBoxSync.stepTempo(be, -1, false);
                    case BUTTON_TEMPO_UP -> MusicBoxSync.stepTempo(be, 1, false);
                    case BUTTON_TEMPO_DOWN_FINE -> MusicBoxSync.stepTempo(be, -1, true);
                    case BUTTON_TEMPO_UP_FINE -> MusicBoxSync.stepTempo(be, 1, true);
                    case BUTTON_TEMPO_RESET -> MusicBoxSync.resetTempo(be);
                    default -> {
                    }
                }
            }
        });
        return true;
    }

    /**
     * 改一个声部的音量 / 开关（{@link MusicBoxNetwork.SetMix} 的服务端落点）。part 从 0 起；volume &lt; 0 = 不改音量；
     * enabled：0 = 关，1 = 开，其它 = 不改。数值不合法时什么都不做。
     */
    public void applyMix(int part, int volume, int enabled) {
        if (part < 0 || part >= MusicBoxRules.MAX_PARTS || volume > PartMix.MAX_PERCENT) {
            return;
        }
        access.execute((level, pos) -> {
            if (level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                if (volume >= 0) {
                    be.setPartVolume(part, volume);
                }
                if (enabled == 0 || enabled == 1) {
                    be.setPartEnabled(part, enabled == 1);
                }
            }
        });
    }

    /** 跳到第 measure 小节（从 0 起；{@link MusicBoxNetwork.Seek} 的服务端落点）。 */
    public void seek(int measure) {
        access.execute((level, pos) -> {
            if (level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                MusicBoxSync.seek(be, measure);
            }
        });
    }

    /** 选预置曲（{@link MusicBoxNetwork.PickPreset} 的服务端落点）。 */
    public void pickPreset(Player player, String presetId) {
        creativeAction(player, be -> MusicBoxCreative.pickPreset(be, player, presetId));
    }

    /** 选第 part 个声部（从 0 起）的乐器，-1 = 空（{@link MusicBoxNetwork.PickInstrument} 的服务端落点）。 */
    public void pickInstrument(Player player, int part, int instrument) {
        creativeAction(player, be -> MusicBoxCreative.pickInstrument(be, player, part, instrument));
    }

    /** 凭空给东西的操作：只认创造模式、正开着这个界面且离盒子够近的玩家。 */
    private void creativeAction(Player player, Consumer<MusicBoxBlockEntity> action) {
        if (player.containerMenu != this || !player.getAbilities().instabuild || !stillValid(player)) {
            return;
        }
        access.execute((level, pos) -> {
            if (level.getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                action.accept(be);
            }
        });
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, MusicBoxRegistry.BLOCK.get());
    }

    /**
     * Shift 点击：盒子里的和暂存区里的 → 背包（先快捷栏后背包，与箱子相同的倒序）；
     * 背包里的总谱 / 已写乐谱 → 空着的谱子格（暂存区不空时放不进去）；乐器 → 第一个空着的、能用的乐器格；
     * 其它（或放不进去）→ 在背包和快捷栏之间移动。放进盒子后不再连续移动同一格剩下的（一次只放一件）。
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean intoBox = false;
        if (index < BOX_SLOTS || index >= STAGING_START) {
            if (!moveItemStackTo(stack, INV_START, SLOTS_END, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean moved = false;
            Slot scoreSlot = slots.get(MusicBoxRules.SCORE_SLOT);
            if (!scoreSlot.hasItem() && scoreSlot.mayPlace(stack)) {
                moved = moveItemStackTo(stack, MusicBoxRules.SCORE_SLOT, MusicBoxRules.SCORE_SLOT + 1, false);
            } else if (MusicBoxRules.isInstrument(stack)) {
                moved = moveItemStackTo(stack, 1, BOX_SLOTS, false);
            }
            intoBox = moved;
            if (!moved) {
                moved = index < HOTBAR_START
                        ? moveItemStackTo(stack, HOTBAR_START, SLOTS_END, false)
                        : moveItemStackTo(stack, INV_START, HOTBAR_START, false);
            }
            if (!moved) {
                return ItemStack.EMPTY;
            }
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return intoBox ? ItemStack.EMPTY : original;
    }

    /** 谱子格：有声部的总谱或已写的原版乐谱，一格一件；暂存区不空时不收（先取走里面的乐器）。 */
    static class ScoreSlot extends Slot {
        private final MusicBoxMenu menu;

        ScoreSlot(MusicBoxMenu menu, Container box, int x, int y) {
            super(box, MusicBoxRules.SCORE_SLOT, x, y);
            this.menu = menu;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return MusicBoxRules.acceptsInScoreSlot(stack) && menu.stagingEmpty();
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * 乐器格 i（1..18）：只在 i ≤ 能用的格数时能放 Music Maker 乐器，一格一件；任何时候都能取出。
     * 在当前页（{@link MusicBoxMenu#page()}）上、而且能用或者里面还留着东西时才显示（{@link #isActive}）。
     */
    public static class InstrumentSlot extends Slot {
        private final MusicBoxMenu menu;
        /** 第几个声部（从 1 起）。 */
        public final int part;

        InstrumentSlot(MusicBoxMenu menu, Container box, int part, int x, int y) {
            super(box, part, x, y);
            this.menu = menu;
            this.part = part;
        }

        public boolean usable() {
            return part <= menu.usableSlots();
        }

        /** 这个格子在当前页上。 */
        public boolean onPage() {
            return pageOf(part) == menu.page();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return usable() && MusicBoxRules.isInstrument(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean isActive() {
            return (usable() || hasItem()) && onPage();
        }
    }

    /** 暂存区的格子：只能取出，手动放不进去。 */
    public static class StagingSlot extends Slot {
        StagingSlot(Container staging, int index, int x, int y) {
            super(staging, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }
}
