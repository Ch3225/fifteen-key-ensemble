package io.github.ch3225.fifteenkey.musicbox.client;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import net.minecraft.core.registries.BuiltInRegistries;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxMenu;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxNetwork;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRules;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 合奏音乐盒的界面（仅客户端，决策 #13）。外观照原版容器：浅灰面板、立体边框、凹进去的格子，全部用填充色画（没有贴图），
 * 所以格子可以按声部数显示 / 隐藏。布局常量见 {@link MusicBoxMenu}；304×224，GUI 427×240 和 320×240 时都放得下。
 *
 * <ul>
 *   <li><b>声部行</b>：谱子放进去后每个声部一行——声部号和名字（太长截断加省略号）、乐器格、音量滑条（0–100 %，默认 100）、开关。
 *       声部多于 4 个时分页（鼠标滚轮或点右边的页条翻页；页码在标题行右边）。音量 / 开关属于这个盒子，经
 *       {@link MusicBoxNetwork#sendMix} 发给服务端，服务端存进方块实体并在播放中立刻通知引擎；界面显示的是服务端同步回来的值。</li>
 *   <li>空着的、能用的乐器格里淡淡地画出这个声部在编辑器里设的乐器；悬停显示声部名和那件乐器。</li>
 *   <li><b>创造模式</b>另有三样（决策 #19）：谱子格和各乐器格旁的 ▾ 打开可搜索的下拉列表（{@link PickList}），
 *       按钮行末尾是“填充乐器”。列表开着时鼠标、键盘输入只给它。</li>
 *   <li><b>暂存区</b>（右下，6×3）：拿走谱子后声部格里的乐器搬到这里，只能取出；它不空时谱子格不收新的谱子，状态行和悬停提示说明。</li>
 *   <li>五个控制按钮（播放 ▶、暂停 ⏸、停止 ■、单曲循环开关、同步开关）发原版的“容器按钮”包（{@link MusicBoxMenu#BUTTON_PLAY} 等）；
 *       图标是图集 {@code textures/gui/music_box_controls.png}（脚本 {@code tools/gen_music_box_controls.py}）；
 *       不能用的按钮变暗，循环 / 同步开时按钮泛绿、图标变绿。悬停都有说明。按钮行下面一行是状态文字，太长时截断加省略号（不缩小）。</li>
 *   <li>按钮行最右边是<b>播放速度</b>：[−] ♩ = N [+]（{@link TempoButton}），一格 4，按住 Shift 一格 1，右键点数字回到原速。
 *       只有停在开头时能调，其余时候锁住（两个按钮变暗，数字不变暗）；改过速度时数字变蓝；没有读得出的谱子时不显示。</li>
 *   <li>状态文字右边是<b>进度条</b>（{@link ProgressBar}）：按小节走，拖动松手或滚轮时跳过去；右上方写第几小节 / 共几小节。</li>
 * </ul>
 */
public class MusicBoxScreen extends AbstractContainerScreen<MusicBoxMenu> {
    private static final int LABEL = 0xFF404040;
    private static final int LABEL_UNUSED = 0xFFA03030;
    /** 改过的播放速度（和谱子自己的不一样）。 */
    private static final int LABEL_TEMPO_CHANGED = 0xFF1F4FA8;
    private static final int PANEL = 0xFFC6C6C6;
    private static final int OUTLINE = 0xFF000000;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int SHADE = 0xFF555555;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_FILL = 0xFF8B8B8B;
    private static final int SLOT_FILL_UNUSED = 0xFF9C7A7A;
    /** 盖在提示乐器图标上的半透明格子底色，让图标看起来是淡的。 */
    private static final int GHOST_VEIL = 0xA88B8B8B;
    private static final int ROW_STRIPE = 0x12000000;
    private static final int SWITCH_ON = 0xFF3C9A48;
    private static final int SWITCH_OFF = 0xFF6B6B6B;

    private static final ResourceLocation CONTROLS = ResourceLocation.fromNamespaceAndPath("fifteen_key_ensemble", "textures/gui/music_box_controls.png");
    private static final int ICON_PLAY = 0, ICON_PAUSE = 1, ICON_STOP = 2, ICON_LOOP_OFF = 3, ICON_LOOP_ON = 4, ICON_SYNC_OFF = 5, ICON_SYNC_ON = 6, ICON_FILL = 7;
    /** 图集宽度：一排 16×16 的图标。 */
    private static final int CONTROLS_W = 8 * 16;

    private IconButton play;
    private IconButton pause;
    private IconButton stop;
    private IconButton loop;
    private IconButton sync;
    private IconButton fill;
    private ProgressBar progress;
    private TempoButton tempoDown;
    private TempoButton tempoUp;
    private PickButton scorePick;
    private final PickButton[] instrumentPicks = new PickButton[MusicBoxRules.MAX_PARTS];
    /** 打开着的下拉列表；没有时 null。 */
    private PickList picker;
    /** 列表处理过按下后，对应的松开也要吞掉：原版容器界面在松开时会放下 / 丢出手里拿着的物品。 */
    private boolean swallowRelease;
    private final PartSlider[] sliders = new PartSlider[MusicBoxRules.MAX_PARTS];
    private final PartSwitch[] switches = new PartSwitch[MusicBoxRules.MAX_PARTS];
    private int shownStatus = -1;
    private boolean shownLoop;
    private boolean shownSync;
    /** 速度按钮的提示现在是哪一种：1 = 锁住，0 = 没锁，−1 = 还没设过。 */
    private int shownTempoLocked = -1;

    public MusicBoxScreen(MusicBoxMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = MusicBoxMenu.IMAGE_WIDTH;
        imageHeight = MusicBoxMenu.IMAGE_HEIGHT;
        inventoryLabelY = MusicBoxMenu.INVENTORY_LABEL_Y;
    }

    @Override
    protected void init() {
        super.init();
        play = addRenderableWidget(new IconButton(slotX(0), ICON_PLAY, MusicBoxMenu.BUTTON_PLAY));
        pause = addRenderableWidget(new IconButton(slotX(1), ICON_PAUSE, MusicBoxMenu.BUTTON_PAUSE));
        stop = addRenderableWidget(new IconButton(slotX(2), ICON_STOP, MusicBoxMenu.BUTTON_STOP));
        loop = addRenderableWidget(new IconButton(slotX(3), ICON_LOOP_OFF, MusicBoxMenu.BUTTON_LOOP));
        sync = addRenderableWidget(new IconButton(slotX(4), ICON_SYNC_OFF, MusicBoxMenu.BUTTON_SYNC));
        fill = addRenderableWidget(new IconButton(leftPos + MusicBoxMenu.FILL_X, ICON_FILL, MusicBoxMenu.BUTTON_FILL));
        fill.setTooltip(Tooltip.create(Component.translatable("fifteen_key_ensemble.music_box.fill")));
        progress = addRenderableWidget(new ProgressBar());
        tempoDown = addRenderableWidget(new TempoButton(MusicBoxMenu.TEMPO_MINUS_X, "-",
                MusicBoxMenu.BUTTON_TEMPO_DOWN, MusicBoxMenu.BUTTON_TEMPO_DOWN_FINE));
        tempoUp = addRenderableWidget(new TempoButton(MusicBoxMenu.TEMPO_PLUS_X, "+",
                MusicBoxMenu.BUTTON_TEMPO_UP, MusicBoxMenu.BUTTON_TEMPO_UP_FINE));
        scorePick = addRenderableWidget(new PickButton(leftPos + MusicBoxMenu.SCORE_PICK_X, topPos + MusicBoxMenu.SCORE_Y - 1,
                18, "fifteen_key_ensemble.music_box.pick_score", true, this::openScoreList));
        picker = null;
        for (int part = 1; part <= MusicBoxRules.MAX_PARTS; part++) {
            int y = topPos + MusicBoxMenu.rowY(part) + 2;
            int p = part;
            instrumentPicks[part - 1] = addRenderableWidget(new PickButton(leftPos + MusicBoxMenu.INSTRUMENT_PICK_X, y,
                    MusicBoxMenu.WIDGET_H, "fifteen_key_ensemble.music_box.pick_instrument", false, () -> openInstrumentList(p)));
            sliders[part - 1] = addRenderableWidget(new PartSlider(leftPos + MusicBoxMenu.SLIDER_X, y, part));
            switches[part - 1] = addRenderableWidget(new PartSwitch(leftPos + MusicBoxMenu.SWITCH_X, y, part));
        }
        shownStatus = -1;
        shownTempoLocked = -1;
        updateButton();
        updateTempo();
        refreshRows();
    }

    private int slotX(int i) {
        return leftPos + MusicBoxMenu.BUTTON_X + i * MusicBoxMenu.BUTTON_STEP;
    }

    /** 发“容器按钮”包给服务端。 */
    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    /** 控制按钮：原版按钮底 + 图集里的一个 16×16 图标；不可用时变暗，开关按钮（循环、同步）开着时泛绿。 */
    private final class IconButton extends Button {
        private int icon;
        private boolean lit;

        IconButton(int x, int icon, int buttonId) {
            super(x, topPos + MusicBoxMenu.BUTTON_Y, 20, 20, Component.empty(), b -> press(buttonId), DEFAULT_NARRATION);
            this.icon = icon;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            if (lit) {
                g.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, 0x5040C060);
            }
            g.setColor(1f, 1f, 1f, active ? 1f : 0.4f);
            g.blit(CONTROLS, getX() + 2, getY() + 2, icon * 16, 0, 16, 16, CONTROLS_W, 16);
            g.setColor(1f, 1f, 1f, 1f);
        }
    }

    /**
     * 一个声部的音量滑条（0–100 %，文字是百分数）。拖动 / 点击时把整数百分数发给服务端（变了才发）；
     * 平时显示服务端同步回来的值，刚操作过的 0.6 秒内不被同步值覆盖（免得拖动时跳回去）。
     */
    private final class PartSlider extends AbstractSliderButton {
        private final int part;
        private int lastSent = 100;
        private long lastUserMs;

        PartSlider(int x, int y, int part) {
            super(x, y, MusicBoxMenu.SLIDER_W, MusicBoxMenu.WIDGET_H, Component.empty(), 1.0);
            this.part = part;
            setTooltip(Tooltip.create(Component.translatable("fifteen_key_ensemble.music_box.volume_tip")));
            updateMessage();
        }

        int percent() {
            return (int) Math.round(value * 100.0);
        }

        /**
         * 自己画：原版滑条的旋钮贴图固定 20 高，行高只有 14，会盖到相邻行（1.20.1 的原版滑条画法没法改旋钮高度），
         * 所以轨道和旋钮都用同一套色块，高度跟控件一致。
         */
        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = width, h = height;
            g.fill(x, y, x + w, y + h, OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF2B2B2B);
            int knobW = 8;
            int kx = x + (int) (value * (w - knobW));
            boolean hot = isHoveredOrFocused();
            // 先画百分数、后画半透明的旋钮：旋钮正好划过中间的数字时数字仍然看得清
            Component label = getMessage();
            g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2 + 1, 0xFFFFFFFF, true);
            g.fill(kx, y, kx + knobW, y + h, OUTLINE);
            g.fill(kx + 1, y + 1, kx + knobW - 1, y + h - 1, hot ? 0xB0FFFFFF : 0xA0E0E0E0);
            g.fill(kx + 1, y + h - 2, kx + knobW - 1, y + h - 1, 0xB09A9A9A);
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(percent() + "%"));
        }

        @Override
        protected void applyValue() {
            lastUserMs = System.currentTimeMillis();
            int v = percent();
            if (v != lastSent) {
                lastSent = v;
                MusicBoxNetwork.sendMix(menu.containerId, part - 1, v, MusicBoxNetwork.KEEP);
            }
        }

        /** 把服务端同步来的值显示出来（刚操作过时不动）。 */
        void syncFromMenu() {
            if (System.currentTimeMillis() - lastUserMs < 600) {
                return;
            }
            int v = menu.partVolume(part);
            if (v != percent()) {
                value = v / 100.0;
                lastSent = v;
                updateMessage();
            }
        }
    }

    /**
     * 进度条，一格一小节。平时显示服务端同步来的位置；按住拖动时只移动显示，松手才跳（免得一路重新起奏），
     * 滚轮一次跳一小节。跳了之后 0.6 秒内不被同步值覆盖（免得先弹回旧位置）。
     */
    private final class ProgressBar extends AbstractWidget {
        private boolean dragging;
        private int target;
        private long sentMs;

        ProgressBar() {
            super(leftPos + MusicBoxMenu.PROGRESS_X, topPos + MusicBoxMenu.PROGRESS_Y, MusicBoxMenu.PROGRESS_W,
                    MusicBoxMenu.PROGRESS_H, Component.empty());
            showTip(true);
        }

        private void showTip(boolean show) {
            setTooltip(show ? Tooltip.create(Component.translatable("fifteen_key_ensemble.music_box.seek_tip")) : null);
        }

        /** 现在显示的是第几小节（从 0 起）。 */
        int shown() {
            boolean mine = dragging || System.currentTimeMillis() - sentMs < 600;
            return Math.max(0, Math.min(menu.measureCount() - 1, mine ? target : menu.measure()));
        }

        private void send() {
            sentMs = System.currentTimeMillis();
            MusicBoxNetwork.sendSeek(menu.containerId, target);
        }

        void step(int by) {
            target = Math.max(0, Math.min(menu.measureCount() - 1, shown() + by));
            send();
        }

        private void aim(double mx) {
            int n = menu.measureCount();
            target = Math.max(0, Math.min(n - 1, (int) Math.floor((mx - getX() - 1) / (width - 2) * n)));
        }

        @Override
        public void onClick(double mx, double my) {
            dragging = true;
            showTip(false);
            aim(mx);
        }

        @Override
        protected void onDrag(double mx, double my, double dx, double dy) {
            if (dragging) {
                aim(mx);
            }
        }

        /** 松手（在哪里松都算）。返回是不是正在拖。 */
        boolean drop() {
            if (!dragging) {
                return false;
            }
            dragging = false;
            showTip(true);
            send();
            return true;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), n = Math.max(1, menu.measureCount()), inner = width - 2;
            g.fill(x, y, x + width, y + height, OUTLINE);
            g.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFF2B2B2B);
            int from = x + 1 + inner * shown() / n, to = Math.max(from + 2, x + 1 + inner * (shown() + 1) / n);
            g.fill(x + 1, y + 1, from, y + height - 1, SWITCH_ON);
            if (inner / n >= 4) { // 小节放得下时画分隔线
                for (int m = 1; m < n; m++) {
                    int lx = x + 1 + inner * m / n;
                    g.fill(lx, y + 1, lx + 1, y + height - 1, 0x40FFFFFF);
                }
            }
            g.fill(from, y + 1, to, y + height - 1, dragging || isHovered() ? 0xFFFFFFFF : 0xFFE0E0E0);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    /** 一个声部的开关（小拨动开关：开 = 绿底、旋钮在右；关 = 灰底、旋钮在左）。显示服务端同步回来的值，点一下发相反的值。 */
    private final class PartSwitch extends Button {
        private final int part;
        private int shownOn = -1;

        PartSwitch(int x, int y, int part) {
            super(x, y, MusicBoxMenu.SWITCH_W, MusicBoxMenu.WIDGET_H, Component.empty(),
                    b -> MusicBoxNetwork.sendMix(menu.containerId, part - 1, -1, togglesTo(part)), DEFAULT_NARRATION);
            this.part = part;
        }

        void refresh() {
            int on = menu.partEnabled(part) ? 1 : 0;
            if (on != shownOn) {
                shownOn = on;
                setTooltip(Tooltip.create(Component.translatable(on == 1 ? "fifteen_key_ensemble.music_box.switch_tip_on"
                        : "fifteen_key_ensemble.music_box.switch_tip_off")));
            }
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean on = menu.partEnabled(part);
            int x = getX(), y = getY(), w = width, h = height;
            g.fill(x, y, x + w, y + h, OUTLINE);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, on ? SWITCH_ON : SWITCH_OFF);
            int knobW = 12;
            int kx = on ? x + w - 1 - knobW : x + 1;
            g.fill(kx, y + 1, kx + knobW, y + h - 1, isHoveredOrFocused() ? 0xFFFFFFFF : 0xFFE0E0E0);
            g.fill(kx, y + h - 2, kx + knobW, y + h - 1, 0xFF9A9A9A);
            Component label = Component.translatable(on ? "fifteen_key_ensemble.music_box.switch.on" : "fifteen_key_ensemble.music_box.switch.off");
            int tw = font.width(label);
            int labelLeft = on ? x + 1 : x + 1 + knobW;
            int labelW = w - 2 - knobW;
            g.drawString(font, label, labelLeft + (labelW - tw) / 2, y + (h - 8) / 2 + 1, 0xFFFFFFFF, false);
        }
    }

    /** 点第 part 个声部的开关后要发的值：现在开着就发 0（关），否则 1（开）。 */
    private int togglesTo(int part) {
        return menu.partEnabled(part) ? 0 : 1;
    }

    private boolean creative() {
        return minecraft != null && minecraft.player != null && minecraft.player.getAbilities().instabuild;
    }

    /**
     * 画着 ▾ 的小按钮。framed = 原版按钮底 + 白箭头（选曲）；否则只画一个灰箭头、悬停才有底色：
     * 选曲时乐器已经自动配好，逐个换乐器是次要入口，不能比选曲显眼。
     */
    private static final class PickButton extends Button {
        private final boolean framed;

        PickButton(int x, int y, int h, String tipKey, boolean framed, Runnable open) {
            super(x, y, MusicBoxMenu.PICK_W, h, Component.empty(), b -> open.run(), DEFAULT_NARRATION);
            this.framed = framed;
            setTooltip(Tooltip.create(Component.translatable(tipKey)));
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            if (framed) {
                super.renderWidget(g, mouseX, mouseY, partialTick);
            } else if (isHoveredOrFocused()) {
                g.fill(getX(), getY(), getX() + width, getY() + height, 0x80FFFFFF);
            }
            int x = getX() + 2, y = getY() + height / 2 - 1;
            for (int i = 0; i < 3; i++) {
                g.fill(x + i, y + i, x + 5 - i, y + i + 1, framed ? 0xFFFFFFFF : SHADE);
            }
        }
    }

    /**
     * 播放速度的 − / +：原版按钮底，符号自己画在正中（按钮只有 11 宽，交给原版写字的话地方不够，字会来回滚动）。
     * 按住 Shift 点 = 细调。
     */
    private final class TempoButton extends Button {
        private final String sign;

        TempoButton(int x, String sign, int buttonId, int fineButtonId) {
            super(leftPos + x, topPos + MusicBoxMenu.TEMPO_Y, MusicBoxMenu.TEMPO_BUTTON, MusicBoxMenu.TEMPO_BUTTON,
                    Component.empty(), b -> press(hasShiftDown() ? fineButtonId : buttonId), DEFAULT_NARRATION);
            this.sign = sign;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            g.drawString(font, sign, getX() + (width - font.width(sign) + 1) / 2, getY() + 2, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        }
    }

    private void openScoreList() {
        CompoundTag tag = ItemNbt.get(menu.scoreStack());
        // 总谱上不记来自哪首预置曲，按标题认“当前这首”
        String title = tag == null ? "" : tag.getString(ScoreItem.KEY_TITLE);
        List<PickList.Row> rows = new ArrayList<>();
        for (PresetScores.Summary s : PresetScoreManager.clientList()) {
            rows.add(new PickList.Row(ItemStack.EMPTY, s.title(), s.author(), s.id(), s.title().equals(title),
                    () -> MusicBoxNetwork.sendPickPreset(menu.containerId, s.id())));
        }
        picker = new PickList(font, rows, true, scorePick.getX(), scorePick.getY() + scorePick.getHeight(), width, height);
    }

    private void openInstrumentList(int part) {
        ItemStack current = menu.boxItem(part);
        List<PickList.Row> rows = new ArrayList<>();
        rows.add(new PickList.Row(ItemStack.EMPTY,
                Component.translatable("fifteen_key_ensemble.music_box.instrument_none").getString(), "", "", current.isEmpty(),
                () -> MusicBoxNetwork.sendPickInstrument(menu.containerId, part - 1, -1)));
        for (int i = 0; i < MusicMakerInstruments.count(); i++) {
            if (MusicMakerInstruments.get(i) instanceof Item item) {
                int id = i;
                rows.add(new PickList.Row(new ItemStack(item), item.getDescription().getString(), "",
                        String.valueOf(BuiltInRegistries.ITEM.getKey(item)), current.is(item),
                        () -> MusicBoxNetwork.sendPickInstrument(menu.containerId, part - 1, id)));
            }
        }
        PickButton anchor = instrumentPicks[part - 1];
        picker = new PickList(font, rows, false, anchor.getX(), anchor.getY() + anchor.getHeight(), width, height);
    }

    /** 当前页上的行：显示 / 隐藏滑条、开关和 ▾，并同步显示值；顺带更新创造模式的控件。 */
    private void refreshRows() {
        int usable = menu.usableSlots();
        int page = menu.page();
        boolean creative = creative();
        scorePick.visible = creative;
        fill.visible = creative;
        fill.active = menu.canFill();
        progress.visible = menu.canSeek();
        progress.active = progress.visible;
        if (!creative) {
            picker = null;
        }
        for (int part = 1; part <= MusicBoxRules.MAX_PARTS; part++) {
            boolean show = part <= usable && MusicBoxMenu.pageOf(part) == page;
            PartSlider s = sliders[part - 1];
            PartSwitch w = switches[part - 1];
            if (s == null || w == null) {
                continue;
            }
            s.visible = show;
            s.active = show;
            w.visible = show;
            w.active = show;
            instrumentPicks[part - 1].visible = show && creative;
            if (show) {
                s.syncFromMenu();
                w.refresh();
            }
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateButton();
        updateTempo();
        refreshRows();
    }

    /** 速度的 − / +：没有读得出的谱子时不显示；锁住时变暗，提示改成说明为什么不能调。 */
    private void updateTempo() {
        if (tempoDown == null || tempoUp == null) {
            return;
        }
        boolean show = menu.hasTempo();
        boolean locked = menu.tempoLocked();
        tempoDown.visible = show;
        tempoUp.visible = show;
        tempoDown.active = show && !locked;
        tempoUp.active = show && !locked;
        int state = locked ? 1 : 0;
        if (state != shownTempoLocked) {
            shownTempoLocked = state;
            tempoDown.setTooltip(Tooltip.create(Component.translatable(locked ? "fifteen_key_ensemble.music_box.tempo.locked"
                    : "fifteen_key_ensemble.music_box.tempo.slower")));
            tempoUp.setTooltip(Tooltip.create(Component.translatable(locked ? "fifteen_key_ensemble.music_box.tempo.locked"
                    : "fifteen_key_ensemble.music_box.tempo.faster")));
        }
    }

    /** 鼠标在速度的文字区上（没有读得出的谱子时总是 false）。 */
    private boolean inTempoLabel(double mx, double my) {
        int x = leftPos + MusicBoxMenu.TEMPO_LABEL_X, y = topPos + MusicBoxMenu.TEMPO_Y;
        return menu.hasTempo() && mx >= x && mx < x + MusicBoxMenu.TEMPO_LABEL_W && my >= y && my < y + MusicBoxMenu.TEMPO_BUTTON;
    }

    private void updateButton() {
        int s = menu.status();
        boolean looping = menu.loop();
        boolean syncing = menu.sync();
        if (play == null || (s == shownStatus && looping == shownLoop && syncing == shownSync)) {
            return;
        }
        shownStatus = s;
        shownLoop = looping;
        shownSync = syncing;
        boolean playing = s == MusicBoxBlockEntity.STATUS_PLAYING;
        boolean paused = s == MusicBoxBlockEntity.STATUS_PAUSED;
        play.active = s == MusicBoxBlockEntity.STATUS_STOPPED || paused || s == MusicBoxBlockEntity.STATUS_UNREADABLE;
        pause.active = playing;
        stop.active = playing || paused;
        play.setTooltip(Tooltip.create(Component.translatable(paused ? "fifteen_key_ensemble.music_box.resume" : "fifteen_key_ensemble.music_box.play")));
        pause.setTooltip(Tooltip.create(Component.translatable("fifteen_key_ensemble.music_box.pause")));
        stop.setTooltip(Tooltip.create(Component.translatable("fifteen_key_ensemble.music_box.stop")));
        loop.icon = looping ? ICON_LOOP_ON : ICON_LOOP_OFF;
        loop.lit = looping;
        loop.setTooltip(Tooltip.create(Component.translatable(looping ? "fifteen_key_ensemble.music_box.loop_on" : "fifteen_key_ensemble.music_box.loop_off")));
        sync.icon = syncing ? ICON_SYNC_ON : ICON_SYNC_OFF;
        sync.lit = syncing;
        sync.setTooltip(Tooltip.create(Component.translatable(syncing ? "fifteen_key_ensemble.music_box.sync_on" : "fifteen_key_ensemble.music_box.sync_off")));
    }

    // ======================= 自检用的坐标 =======================

    /** 第 part 个声部（从 1 起）的滑条上对应 percent（0–100）的点击位置（GUI 坐标；滑条两端各留 4 像素的旋钮半宽）。 */
    public double[] sliderPoint(int part, int percent) {
        PartSlider s = sliders[part - 1];
        return new double[]{s.getX() + 4 + (s.getWidth() - 8) * percent / 100.0, s.getY() + s.getHeight() / 2.0};
    }

    /** 第 part 个声部（从 1 起）的开关中心（GUI 坐标）。 */
    public double[] switchCenter(int part) {
        PartSwitch w = switches[part - 1];
        return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
    }

    /** 第 part 个声部的滑条 / 开关现在是否显示（在当前页、有这个声部）。 */
    public boolean rowVisible(int part) {
        return sliders[part - 1] != null && sliders[part - 1].visible;
    }

    /** 滑条现在显示的百分数。 */
    public int sliderPercent(int part) {
        return sliders[part - 1].percent();
    }

    /** 翻到第 page 页（从 0 起）。 */
    public void showPage(int page) {
        menu.setPage(page);
        refreshRows();
    }

    // ======================= 翻页 =======================

    private boolean inRows(double mx, double my) {
        return mx >= leftPos + 6 && mx < leftPos + imageWidth - 4
                && my >= topPos + MusicBoxMenu.ROWS_Y && my < topPos + MusicBoxMenu.ROWS_Y + MusicBoxMenu.PAGE_ROWS * MusicBoxMenu.ROW_STEP;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double delta) {
        if (picker != null) {
            picker.scroll(delta);
            return true;
        }
        if (progress.isMouseOver(mx, my)) {
            progress.step(delta > 0 ? 1 : -1);
            return true;
        }
        if (menu.pageCount() > 1 && inRows(mx, my)) {
            showPage(menu.page() + (delta > 0 ? -1 : 1));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, delta);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (picker != null) {
            swallowRelease = true;
            if (!picker.click(mx, my, button)) {
                picker = null;
            }
            return true;
        }
        if (button == 1 && inTempoLabel(mx, my) && !menu.tempoLocked()) {
            press(MusicBoxMenu.BUTTON_TEMPO_RESET);
            return true;
        }
        int pages = menu.pageCount();
        if (button == 0 && pages > 1 && inRows(mx, my) && mx >= leftPos + MusicBoxMenu.PAGEBAR_X - 2) {
            double frac = (my - topPos - MusicBoxMenu.ROWS_Y) / (MusicBoxMenu.PAGE_ROWS * MusicBoxMenu.ROW_STEP);
            showPage((int) Math.floor(frac * pages));
            return true;
        }
        boolean handled = super.mouseClicked(mx, my, button);
        if (picker != null) {
            // 点 ▾ 打开了列表：按钮不能留着焦点，否则打字时会冒出它的悬停提示
            setFocused(null);
            swallowRelease = true;
        }
        return handled;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (swallowRelease) {
            swallowRelease = false;
            return true;
        }
        if (progress.drop()) {
            setDragging(false);
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    /** 列表开着时按键全归它（E、数字键这些物品栏快捷键不能触发）。 */
    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (picker == null) {
            return super.keyPressed(key, scanCode, modifiers);
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            picker = null;
        } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (picker.chooseFirst()) {
                picker = null;
            }
        } else {
            picker.keyPressed(key, scanCode, modifiers);
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (picker != null) {
            picker.charTyped(c, modifiers);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    /** 容器界面的拖动不会交给控件（原版 {@code AbstractContainerScreen.mouseDragged} 不调用 super），滑条要自己转交。 */
    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (picker != null) {
            return true;
        }
        GuiEventListener focused = getFocused();
        if (button == 0 && isDragging() && (focused instanceof PartSlider || focused == progress)) {
            return focused.mouseDragged(mx, my, button, dx, dy);
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 压暗和 renderBg 由 super.render 画（1.21）
        // 列表开着时下面的控件和格子不高亮、不出悬停提示
        boolean open = picker != null;
        super.render(g, open ? -1 : mouseX, open ? -1 : mouseY, partialTick);
        if (open) {
            picker.render(g, mouseX, mouseY, partialTick);
        } else {
            renderTooltip(g, mouseX, mouseY);
        }
    }

    // ======================= 背景 =======================

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        panel(g, x, y, imageWidth, imageHeight);
        ItemStack score = menu.scoreStack();
        // 声部行底纹（交替浅条），只画当前页上有声部的行
        int usable = menu.usableSlots();
        int page = menu.page();
        for (int r = 0; r < MusicBoxMenu.PAGE_ROWS; r++) {
            int part = page * MusicBoxMenu.PAGE_ROWS + r + 1;
            if (part <= usable && r % 2 == 0) {
                int ry = y + MusicBoxMenu.ROWS_Y + r * MusicBoxMenu.ROW_STEP;
                g.fill(x + 6, ry, x + MusicBoxMenu.PAGEBAR_X - 4, ry + MusicBoxMenu.ROW_STEP, ROW_STRIPE);
            }
        }
        pageBar(g, x, y);
        for (Slot s : menu.slots) {
            if (!s.isActive()) {
                continue;
            }
            boolean unused = s instanceof MusicBoxMenu.InstrumentSlot is && !is.usable();
            slotFrame(g, x + s.x, y + s.y, unused);
            if (s instanceof MusicBoxMenu.InstrumentSlot is && is.usable() && !s.hasItem()) {
                ghost(g, score, is.part, x + s.x, y + s.y);
            }
        }
    }

    /** 右边的页条：只有多于一页时画；滑块 = 当前页。 */
    private void pageBar(GuiGraphics g, int x, int y) {
        int pages = menu.pageCount();
        if (pages <= 1) {
            return;
        }
        int bx = x + MusicBoxMenu.PAGEBAR_X, by = y + MusicBoxMenu.ROWS_Y;
        int h = MusicBoxMenu.PAGE_ROWS * MusicBoxMenu.ROW_STEP;
        g.fill(bx, by, bx + MusicBoxMenu.PAGEBAR_W, by + h, SLOT_DARK);
        g.fill(bx + 1, by + 1, bx + MusicBoxMenu.PAGEBAR_W - 1, by + h - 1, SLOT_FILL);
        int th = Math.max(6, (h - 2) / pages);
        int ty = by + 1 + (h - 2 - th) * menu.page() / (pages - 1);
        g.fill(bx + 1, ty, bx + MusicBoxMenu.PAGEBAR_W - 1, ty + th, LIGHT);
        g.fill(bx + MusicBoxMenu.PAGEBAR_W - 2, ty, bx + MusicBoxMenu.PAGEBAR_W - 1, ty + th, SHADE);
    }

    /** 原版容器面板：黑色外框（四角缺一格）、左上白色高光、右下深灰阴影、浅灰底。 */
    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + 1, OUTLINE);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, OUTLINE);
        g.fill(x, y + 1, x + 1, y + h - 1, OUTLINE);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, OUTLINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 1, y + 1, x + w - 3, y + 3, LIGHT);
        g.fill(x + 1, y + 3, x + 3, y + h - 3, LIGHT);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, SHADE);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 3, SHADE);
    }

    /** 原版格子：左上深色、右下白色的 1 像素边，里面中灰。sx, sy = 物品左上角。 */
    private static void slotFrame(GuiGraphics g, int sx, int sy, boolean unused) {
        g.fill(sx - 1, sy - 1, sx + 17, sy, SLOT_DARK);
        g.fill(sx - 1, sy, sx, sy + 17, SLOT_DARK);
        g.fill(sx, sy + 16, sx + 17, sy + 17, LIGHT);
        g.fill(sx + 16, sy, sx + 17, sy + 16, LIGHT);
        g.fill(sx, sy, sx + 16, sy + 16, unused ? SLOT_FILL_UNUSED : SLOT_FILL);
    }

    /** 空格子里的淡色乐器图标：这个声部在编辑器里设的乐器。 */
    private static void ghost(GuiGraphics g, ItemStack score, int part, int sx, int sy) {
        ItemStack ins = MusicBoxRules.defaultInstrument(score, part - 1);
        if (ins.isEmpty()) {
            return;
        }
        g.renderFakeItem(ins, sx, sy);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(sx, sy, sx + 16, sy + 16, GHOST_VEIL);
        g.pose().popPose();
    }

    // ======================= 文字 =======================

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, LABEL, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL, false);
        g.drawString(font, Component.translatable("fifteen_key_ensemble.music_box.staging"), MusicBoxMenu.STAGING_X,
                MusicBoxMenu.INVENTORY_LABEL_Y, LABEL, false);
        int maxW = (progress.visible ? MusicBoxMenu.PROGRESS_X : imageWidth) - 8 - MusicBoxMenu.STATUS_X;
        g.drawString(font, Language.getInstance().getVisualOrder(fit(statusText(menu.status()), maxW)),
                MusicBoxMenu.STATUS_X, MusicBoxMenu.STATUS_Y, LABEL, false);
        if (progress.visible) {
            Component at = Component.translatable("fifteen_key_ensemble.music_box.measure", menu.measureNumber(progress.shown()),
                    menu.measureNumber(menu.measureCount() - 1));
            g.drawString(font, at, imageWidth - 8 - font.width(at), MusicBoxMenu.MEASURE_Y, LABEL, false);
        }
        if (menu.hasTempo()) {
            Component tempo = Component.translatable("fifteen_key_ensemble.music_box.tempo", menu.tempo());
            // 锁住时数字不变暗：播放中也要看得清现在是多少、是不是改过（锁没锁看两边的按钮）
            int color = menu.tempo() == menu.tempoDefault() ? LABEL : LABEL_TEMPO_CHANGED;
            g.drawString(font, tempo, MusicBoxMenu.TEMPO_LABEL_X + (MusicBoxMenu.TEMPO_LABEL_W - font.width(tempo)) / 2,
                    MusicBoxMenu.TEMPO_Y + 2, color, false);
        }
        int pages = menu.pageCount();
        if (pages > 1) { // 跟在标题后面：右上角常被别的模组的背包整理按钮占着
            Component p = Component.translatable("fifteen_key_ensemble.music_box.page", menu.page() + 1, pages);
            g.drawString(font, p, titleLabelX + font.width(title) + 8, titleLabelY, LABEL, false);
        }
        ItemStack score = menu.scoreStack();
        int nameW = MusicBoxMenu.INSTRUMENT_X - 6 - 8;
        for (Slot s : menu.slots) {
            if (s instanceof MusicBoxMenu.InstrumentSlot is && s.isActive()) {
                MusicBoxRules.PartInfo info = MusicBoxRules.partInfo(score, is.part - 1);
                String n = is.part + " ";
                Component name = is.usable()
                        ? (info == null || info.name().isEmpty() ? Component.translatable("fifteen_key_ensemble.score.untitled")
                        : Component.literal(info.name()))
                        : Component.empty();
                Component line = Component.literal(n).append(name);
                g.drawString(font, Language.getInstance().getVisualOrder(fit(line, nameW)), 8, s.y + 4,
                        is.usable() ? LABEL : LABEL_UNUSED, false);
            }
        }
    }

    /** 放不下时截断并加“…”（不缩小文字）。 */
    private FormattedText fit(Component text, int maxW) {
        if (font.width(text) <= maxW) {
            return text;
        }
        String ellipsis = "…";
        return FormattedText.composite(font.substrByWidth(text, maxW - font.width(ellipsis)), FormattedText.of(ellipsis));
    }

    static Component statusText(int status) {
        return Component.translatable(switch (status) {
            case MusicBoxBlockEntity.STATUS_NO_INSTRUMENT -> "fifteen_key_ensemble.music_box.status.no_instrument";
            case MusicBoxBlockEntity.STATUS_STOPPED -> "fifteen_key_ensemble.music_box.status.stopped";
            case MusicBoxBlockEntity.STATUS_PLAYING -> "fifteen_key_ensemble.music_box.status.playing";
            case MusicBoxBlockEntity.STATUS_PAUSED -> "fifteen_key_ensemble.music_box.status.paused";
            case MusicBoxBlockEntity.STATUS_UNREADABLE -> "fifteen_key_ensemble.music_box.status.unreadable";
            case MusicBoxBlockEntity.STATUS_STAGING -> "fifteen_key_ensemble.music_box.status.staging";
            default -> "fifteen_key_ensemble.music_box.status.no_score";
        });
    }

    /**
     * 悬停提示：空着的、能用的乐器格——声部号和名字、编辑器里设的乐器；
     * 手里拿着能放的谱子、悬停在谱子格上而暂存区不空——说明要先取走暂存区的乐器；
     * 播放速度的数字——原速是多少、右键回到原速（锁住时说明为什么不能调）。其余照原版。
     */
    @Override
    protected void renderTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (menu.getCarried().isEmpty() && hoveredSlot instanceof MusicBoxMenu.InstrumentSlot is
                && is.usable() && !is.hasItem()) {
            ItemStack score = menu.scoreStack();
            MusicBoxRules.PartInfo info = MusicBoxRules.partInfo(score, is.part - 1);
            List<Component> lines = new ArrayList<>();
            Component name = info == null || info.name().isEmpty()
                    ? Component.translatable("fifteen_key_ensemble.score.untitled") : Component.literal(info.name());
            lines.add(Component.translatable("fifteen_key_ensemble.music_box.part", is.part, name));
            ItemStack ins = MusicBoxRules.defaultInstrument(score, is.part - 1);
            if (!ins.isEmpty()) {
                lines.add(Component.translatable("fifteen_key_ensemble.music_box.part_instrument", ins.getItem().getDescription())
                        .withStyle(ChatFormatting.GRAY));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
            return;
        }
        if (hoveredSlot != null && hoveredSlot.index == MusicBoxRules.SCORE_SLOT && !menu.stagingEmpty()
                && !hoveredSlot.hasItem() && MusicBoxRules.acceptsInScoreSlot(menu.getCarried())) {
            g.renderTooltip(font, Component.translatable("fifteen_key_ensemble.music_box.staging_block"), mouseX, mouseY);
            return;
        }
        if (menu.getCarried().isEmpty() && inTempoLabel(mouseX, mouseY)) {
            Component tip = menu.tempoLocked() ? Component.translatable("fifteen_key_ensemble.music_box.tempo.locked")
                    : Component.translatable("fifteen_key_ensemble.music_box.tempo.tooltip", menu.tempoDefault());
            g.renderTooltip(font, font.split(tip, 170), mouseX, mouseY); // 170 = 原版按钮提示的折行宽度
            return;
        }
        super.renderTooltip(g, mouseX, mouseY);
    }
}
