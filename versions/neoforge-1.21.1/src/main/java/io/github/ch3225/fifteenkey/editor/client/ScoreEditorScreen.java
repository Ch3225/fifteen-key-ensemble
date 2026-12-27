package io.github.ch3225.fifteenkey.editor.client;

import io.github.ch3225.fifteenkey.editor.LibraryHandler;
import io.github.ch3225.fifteenkey.core.editor.LibraryView;
import io.github.ch3225.fifteenkey.core.editor.EditorHost;
import io.github.ch3225.fifteenkey.core.editor.EditorListener;
import io.github.ch3225.fifteenkey.core.editor.EditorUi;
import io.github.ch3225.fifteenkey.core.editor.NearbyPlayhead;
import io.github.ch3225.fifteenkey.core.editor.ScoreEditorUi;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.editor.ScoreEditorOpener;
import io.github.ch3225.fifteenkey.editor.ScoreSaveHandler;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.mm.client.PreviewSounds;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.IntSupplier;

/**
 * 编辑器的 Screen 外壳（仅客户端）。它同时是 {@link EditorHost} 的真实实现（Music Maker 试听、发包保存、关闭）
 * 和 {@link EditorListener}（网络层的保存结果从这里进来）。
 *
 * <p>界面本身全部交给一个 {@link EditorUi}（与 Minecraft 无关的界面逻辑）：这里只把 Screen 的事件原样转过去，
 * 并每帧用当前的 GuiGraphics 建一个 {@link GuiScoreCanvas} 交给它画。界面对象由 {@link #createUi} 这一个工厂方法创建，
 * 换成真正的界面只需改那一行。</p>
 *
 * <ul>
 *   <li>init（第一次显示和每次窗口大小变化）→ {@code resize(width, height)}</li>
 *   <li>render → 先画默认的暗色背景，再 {@code render(canvas, mouseX, mouseY)}</li>
 *   <li>tick、鼠标按下 / 松开 / 拖动 / 滚轮、按键按下 / 松开、字符输入 → 同名方法；
 *       界面返回 false 时走 Screen 的默认处理（例如 Esc 关闭界面）</li>
 *   <li>界面关闭（{@link #removed}，无论是 Esc、{@link #close()} 还是被别的界面顶掉）→ {@code onClose()}，只调用一次</li>
 *   <li>网络层的保存结果 → 先记下新的 id / 版本，再 {@code onSaveResult(...)}</li>
 * </ul>
 * 界面不暂停游戏（单人游戏里暂停会让内置服务器停下，保存结果就回不来）。
 */
public class ScoreEditorScreen extends Screen implements EditorHost, EditorListener {
    private final InteractionHand hand;
    private @Nullable UUID id;
    private int version;
    private final Score score;
    private final PreviewSounds previews = new PreviewSounds();
    private List<InstrumentInfo> instruments;
    private @Nullable EditorUi ui;
    /** ui.onClose() 已经调用过（保证只调一次，也让关闭过程中的 close() 不再重入）。 */
    private boolean uiClosed;

    /** 界面逻辑为 null 时用 {@link #createUi}。 */
    private final @Nullable BiFunction<Score, EditorHost, EditorUi> uiFactory;

    public ScoreEditorScreen(InteractionHand hand, @Nullable UUID id, int version, Score score) {
        this(hand, id, version, score, null);
    }

    /**
     * 用指定的界面逻辑工厂（自检辅助 mod 用它打开画布测试图；游戏里正常打开走上面的构造函数）。
     */
    public ScoreEditorScreen(InteractionHand hand, @Nullable UUID id, int version, Score score,
                             @Nullable BiFunction<Score, EditorHost, EditorUi> uiFactory) {
        super(Component.translatable("fifteen_key_ensemble.editor.title"));
        this.hand = hand;
        this.id = id;
        this.version = version;
        this.score = score;
        this.uiFactory = uiFactory;
    }

    /**
     * ★ 界面工厂：编辑器用哪个界面逻辑只由这一行决定。★
     */
    private static EditorUi createUi(Score score, EditorHost host) {
        return new ScoreEditorUi(score, host);
    }

    // ======================= EditorHost =======================

    @Override
    public List<InstrumentInfo> instruments() {
        if (instruments == null || instruments.isEmpty()) {
            instruments = MusicMakerInstruments.list();
        }
        return instruments;
    }

    @Override
    public void noteOn(int instrumentId, int midi, int velocity) {
        previews.noteOn(instrumentId, midi, velocity);
    }

    @Override
    public void noteOff(int instrumentId, int midi) {
        previews.noteOff(instrumentId, midi);
    }

    @Override
    public void allNotesOff() {
        previews.allNotesOff();
    }

    /**
     * 发给服务端保存。每次调用都发（防连点由界面自己管）；同一连接上的分片按顺序到达，服务端逐个保存。
     * 乐谱太大发不出去时立即以失败结果回调。
     */
    @Override
    public void save(Score toSave) {
        send(toSave, ScoreSaveHandler.SIGN_NONE);
    }

    /** 署名：和保存同一条消息，多一个标记。 */
    @Override
    public void sign(Score toSign, boolean update) {
        send(toSign, update ? ScoreSaveHandler.SIGN_UPDATE : ScoreSaveHandler.SIGN_NEW);
    }

    private void send(Score toSave, int sign) {
        if (Minecraft.getInstance().getConnection() == null) {
            // 没有进入世界（没有到服务端的连接，例如自检时在标题画面打开）：发不出去，直接以失败结果回调，不能抛异常
            onSaveResult(false, -1, ScoreSaveHandler.MSG_NOT_HELD);
            return;
        }
        if (!EditorNetwork.sendSave(hand, id, version, toSave, sign)) {
            onSaveResult(false, -1, ScoreEditorOpener.MSG_TOO_LARGE);
        }
    }

    @Override
    public LibraryView library() {
        return EditorClient.library();
    }

    @Override
    public void takeFromLibrary(UUID piece) {
        if (Minecraft.getInstance().getConnection() == null) {
            onSaveResult(false, -1, LibraryHandler.MSG_NOT_HELD);
            return;
        }
        EditorNetwork.sendTake(hand, piece);
    }

    @Override
    public void removeFromLibrary(UUID piece) {
        if (Minecraft.getInstance().getConnection() != null) {
            EditorNetwork.sendRemove(hand, piece);
        }
    }

    /**
     * 自检辅助 mod 用：非 null 时 {@link #heldModifiers} 报告它给的修饰键，而不是真实键盘
     * （脚本回放的“按住 Ctrl 点击”没有真实按键）。正常游戏里一直是 null。
     */
    private static @Nullable IntSupplier heldModifiersOverride;

    public static void setHeldModifiersOverride(@Nullable IntSupplier override) {
        heldModifiersOverride = override;
    }

    /** 此刻真正按着的 Shift / Ctrl / Alt（直接查 GLFW 键盘状态；macOS 上 Ctrl 位 = Command，与原版一致）。 */
    @Override
    public int heldModifiers() {
        IntSupplier o = heldModifiersOverride;
        if (o != null) {
            return o.getAsInt();
        }
        return (hasShiftDown() ? GLFW.GLFW_MOD_SHIFT : 0)
                | (hasControlDown() ? GLFW.GLFW_MOD_CONTROL : 0)
                | (hasAltDown() ? GLFW.GLFW_MOD_ALT : 0);
    }

    /** 附近正在播放的合奏音乐盒（与十五键界面跟弹同一来源），近的在前。 */
    @Override
    public List<NearbyPlayhead.Source> nearbyPlayback() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return List.of();
        }
        // 只认合奏音乐盒：节拍器的拍子轨也是方块声源
        List<PlaybackClient.BlockSource> found = PlaybackClient.blockSources(player.getX(), player.getY(), player.getZ(),
                NearbyPlayhead.RANGE, p -> mc.level.getBlockState(p).is(MusicBoxRegistry.BLOCK.get()));
        if (found.isEmpty()) {
            return List.of();
        }
        List<NearbyPlayhead.Source> out = new ArrayList<>(found.size());
        for (PlaybackClient.BlockSource s : found) {
            out.add(new NearbyPlayhead.Source(s.score(), s.seconds(), s.loopSeconds(), s.played()));
        }
        return out;
    }

    /** 关闭编辑器（不保存）。界面已经在关闭过程中时什么都不做。 */
    @Override
    public void close() {
        if (!uiClosed) {
            onClose();
        }
    }

    // ======================= EditorListener =======================

    /** 网络层收到保存结果：先记下新的 id / 版本（之后再保存时用），再通知界面逻辑。 */
    void acceptSaveResult(EditorNetwork.SaveResult msg) {
        if (msg.ok()) {
            id = msg.id();
            version = msg.version();
        }
        onSaveResult(msg.ok(), msg.version(), msg.messageKey());
    }

    /** 转给界面逻辑；界面已经关闭（例如关闭时自动保存失败）时改在动作栏提示。 */
    @Override
    public void onSaveResult(boolean ok, int newVersion, String messageKey) {
        if (ui != null && !uiClosed) {
            ui.onSaveResult(ok, newVersion, messageKey);
        } else if (minecraft != null && minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable(messageKey), true);
        }
    }

    // ======================= Screen → EditorUi =======================

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        if (ui == null) {
            ui = uiFactory != null ? uiFactory.apply(score, this) : createUi(score, this);
        }
        ui.resize(width, height);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g); // 只压暗；1.21 的 renderBackground 还会模糊
        if (ui != null) {
            GuiScoreCanvas canvas = new GuiScoreCanvas(g, font);
            ui.render(canvas, mouseX, mouseY);
            canvas.finish();
        }
    }

    @Override
    public void tick() {
        if (ui != null) {
            ui.tick();
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return (ui != null && ui.mouseClicked(x, y, button)) || super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return (ui != null && ui.mouseReleased(x, y, button)) || super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return (ui != null && ui.mouseDragged(x, y, button, dx, dy)) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return (ui != null && ui.mouseScrolled(x, y, scrollY)) || super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return (ui != null && ui.keyPressed(keyCode, scanCode, modifiers)) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return (ui != null && ui.keyReleased(keyCode, scanCode, modifiers)) || super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        return (ui != null && ui.charTyped(ch, modifiers)) || super.charTyped(ch, modifiers);
    }

    /** 界面被关掉或被别的界面顶掉（Esc、{@link #close()} 都经由 onClose → setScreen(null) 到这里）。 */
    @Override
    public void removed() {
        if (!uiClosed) {
            uiClosed = true;
            if (ui != null) {
                ui.onClose();
            }
            EditorClient.clearLibrary();
        }
        allNotesOff();
    }
}
