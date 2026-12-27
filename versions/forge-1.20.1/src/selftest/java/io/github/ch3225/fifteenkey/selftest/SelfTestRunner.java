package io.github.ch3225.fifteenkey.selftest;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.editor.client.ScoreEditorScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 自检脚本的执行器（仅客户端，全部在客户端主线程 / 渲染线程上运行）。
 *
 * <p><b>时机</b>：每帧在 {@link TickEvent.RenderTickEvent} 的 END 阶段（这一帧的画面已经完整画进主帧缓冲、还没交换到窗口）走一步。
 * 先等加载遮罩（Overlay）消失且有界面在显示（标题画面或别的 mod 先弹出的界面都行），再多等 {@link #SETTLE_FRAMES} 帧，
 * 然后每帧执行一条命令（{@code wait n} 占 n 帧）。所以每条命令的效果都已画进下一帧，{@code shot} 截到的就是前面命令之后的画面。
 * 有的命令要等某件事发生（window、world、hold、waitscreen、waitver、leave）：它们先挂起，每帧检查一次，
 * 做到了才报 OK，超时报 FAIL，之后才执行下一条。
 * 脚本跑完：还在世界里就先退出世界（保存），写 {@code DONE}、把 GUI 缩放恢复成原值（只在内存里改过，从不保存选项文件），
 * 然后 {@link Minecraft#stop()}。整个脚本超过 {@code -Dfifteen_key_ensemble.selftest.timeout}（秒，默认 900）就记 FAIL 并照样收尾。</p>
 *
 * <p><b>鼠标位置</b>：脚本开始后，本类在 {@link ScreenEvent.Render.Pre} 里取消原来的界面绘制，改用脚本里的鼠标位置调用
 * {@code screen.renderWithTooltip(...)}（不动真实光标；窗口在后台 / 没有焦点 / 用户动了鼠标都不影响结果）。
 * 脚本还没 move / click 过时位置是 (-1, -1)（在所有控件外）。鼠标、键盘命令直接调用当前界面自己的事件方法（GUI 坐标）。</p>
 */
public final class SelfTestRunner {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 加载完、有界面之后再等的帧数（让第一个界面完成 init、贴图上传等）。 */
    private static final int SETTLE_FRAMES = 20;
    /** drag 命令中间插的拖动事件个数。 */
    private static final int DRAG_STEPS = 8;
    private static final int WINDOW_RETRY_FRAMES = 20, WINDOW_MAX_FRAMES = 300;
    /** 挂起命令的默认超时（秒）。 */
    private static final double DEFAULT_WAIT_SEC = 20;

    private enum State { WAIT_LOAD, RUN, LEAVING, DONE }

    /** 挂起的命令：每帧 poll 一次，返回 null = 还没完成，否则是 OK 的说明；抛异常 = FAIL。 */
    @FunctionalInterface
    private interface Pending {
        String poll(Minecraft mc) throws Exception;
    }

    private final Path dir;
    private final long scriptDeadline;
    private State state = State.WAIT_LOAD;
    private int settle;
    private List<String> lines = List.of();
    private int pc;
    private int waitFrames;
    private PrintWriter result;
    private double mouseX = -1, mouseY = -1;
    private boolean scriptedMouse;
    /** 开始时的 GUI 缩放（退出前恢复）。 */
    private Integer originalGuiScale;
    /** 正在等待的命令（null = 没有）。 */
    private Pending pending;
    private String pendingLine;
    private long pendingDeadline;
    /** 防重入：加载世界 / 退出世界时主循环会在本类的处理函数里面再跑整帧。 */
    private boolean busy;
    /** Music Maker（命名空间 xercamusic）的声音真正交给声音引擎播放的次数（{@link PlaySoundEvent}），及最近几个名字。 */
    private int mmSounds;
    private final Deque<String> lastSounds = new ArrayDeque<>();
    /** 每个 Music Maker 声音事件的次数（playstart / sounds reset 清零；playcheck 按乐器统计）。 */
    private final Map<net.minecraft.resources.ResourceLocation, Integer> soundCounts = new java.util.HashMap<>();
    /** 自 sounds reset 起各乐器的声音实例音量（最大值 / 个数），给 soundvolcmp 用。 */
    private final Map<Integer, double[]> soundVols = new java.util.TreeMap<>();
    /** 每个 Music Maker 声音交给声音引擎的时刻（sounds reset 清零；节拍器的 mtonsets 用来比较起音时刻）。 */
    private final java.util.List<MetronomeCommands.Onset> onsets = new java.util.ArrayList<>();

    private SelfTestRunner(Path dir) {
        this.dir = dir;
        double sec = 900;
        try {
            sec = Double.parseDouble(System.getProperty("fifteen_key_ensemble.selftest.timeout", "900"));
        } catch (NumberFormatException ignored) {
        }
        this.scriptDeadline = System.nanoTime() + (long) (sec * 1e9);
    }

    static void install(Path dir) {
        MinecraftForge.EVENT_BUS.register(new SelfTestRunner(dir));
    }

    // ======================= 事件 =======================

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END || busy) {
            return;
        }
        busy = true;
        try {
            Minecraft mc = Minecraft.getInstance();
            switch (state) {
                case WAIT_LOAD -> {
                    if (mc.getOverlay() == null && mc.screen != null) {
                        if (++settle >= SETTLE_FRAMES) {
                            begin(mc);
                        }
                    } else {
                        settle = 0;
                    }
                }
                case RUN -> {
                    if (System.nanoTime() > scriptDeadline) {
                        report("FAIL script timeout (fifteen_key_ensemble.selftest.timeout) at line " + pc, null);
                        pending = null;
                        finish(mc);
                    } else {
                        step(mc);
                    }
                }
                case LEAVING -> {
                    if (mc.level == null) {
                        stopGame(mc);
                    }
                }
                case DONE -> {
                }
            }
        } finally {
            busy = false;
        }
    }

    /** 脚本运行期间用脚本里的鼠标位置画界面。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onScreenRender(ScreenEvent.Render.Pre e) {
        if (!scriptedMouse || e.isCanceled()) {
            return;
        }
        e.setCanceled(true);
        e.getScreen().renderWithTooltip(e.getGuiGraphics(), (int) Math.floor(mouseX), (int) Math.floor(mouseY),
                e.getPartialTick());
    }

    /** 记下 Music Maker 的声音（试听发声的证据：声音实例真的交给了声音引擎）。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlaySound(PlaySoundEvent e) {
        SoundInstance s = e.getSound();
        if (s != null && "xercamusic".equals(s.getLocation().getNamespace())) {
            mmSounds++;
            soundCounts.merge(s.getLocation(), 1, Integer::sum);
            // PlaySoundEvent 时声音实例还没“解析”（sound 字段为空，getVolume 会空指针）；先解析一次（引擎随后会再解析，无副作用）
            s.resolve(Minecraft.getInstance().getSoundManager());
            MusicBoxCommands.recordVolume(soundVols, s.getLocation(), s.getVolume());
            onsets.add(new MetronomeCommands.Onset(System.nanoTime(), s.getLocation(), MetronomeCommands.rawPitch(s)));
            lastSounds.addLast(s.getLocation().toString());
            while (lastSounds.size() > 4) {
                lastSounds.removeFirst();
            }
        }
    }

    // ======================= 脚本 =======================

    private void begin(Minecraft mc) {
        state = State.RUN;
        scriptedMouse = true;
        originalGuiScale = mc.options.guiScale().get();
        try {
            Files.createDirectories(dir.resolve("shots"));
            result = new PrintWriter(Files.newBufferedWriter(dir.resolve("result.txt"), StandardCharsets.UTF_8), true);
        } catch (IOException ex) {
            LOGGER.error("Self-test cannot write to {}", dir, ex);
            finish(mc);
            return;
        }
        Path script = dir.resolve("script.txt");
        try {
            lines = new java.util.ArrayList<>(Files.readAllLines(script, StandardCharsets.UTF_8));
            // PowerShell 5 的 Set-Content -Encoding UTF8 会写 BOM：去掉，否则第一条命令不认识
            if (!lines.isEmpty() && lines.get(0).startsWith("﻿")) {
                lines.set(0, lines.get(0).substring(1));
            }
        } catch (IOException ex) {
            report("FAIL read " + script, ex);
            finish(mc);
            return;
        }
        LOGGER.info("Self-test started: {} lines, first screen {}", lines.size(), mc.screen.getClass().getName());
    }

    private void step(Minecraft mc) {
        if (waitFrames > 0) {
            waitFrames--;
            return;
        }
        if (pending != null) {
            try {
                String r = pending.poll(mc);
                if (r != null) {
                    report("OK " + pendingLine + (r.isEmpty() ? "" : " -> " + r), null);
                    pending = null;
                } else if (System.nanoTime() > pendingDeadline) {
                    report("FAIL " + pendingLine, new IllegalStateException("timed out; " + describe(mc)));
                    pending = null;
                }
            } catch (Throwable t) {
                report("FAIL " + pendingLine, t);
                pending = null;
            }
            if (pending == null) {
                pendingDeadline = 0;
            }
            return;
        }
        while (pc < lines.size()) {
            String line = lines.get(pc++).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            try {
                Object r = execute(mc, line);
                if (r instanceof Pending p) {
                    pending = p;
                    pendingLine = line;
                    if (pendingDeadline == 0) {
                        pendingDeadline = System.nanoTime() + (long) (DEFAULT_WAIT_SEC * 1e9);
                    }
                    return;
                }
                report("OK " + line + (r == null ? "" : " -> " + r), null);
            } catch (Throwable t) {
                report("FAIL " + line, t);
            } finally {
                if (pending == null) {
                    pendingDeadline = 0;
                }
            }
            return; // 每帧一条命令
        }
        finish(mc);
    }

    /** 让下一个挂起的命令最多等 sec 秒。 */
    private void timeout(double sec) {
        pendingDeadline = System.nanoTime() + (long) (sec * 1e9);
    }

    private void report(String text, Throwable t) {
        String full = t == null ? text : text + " : " + t;
        if (t == null) {
            LOGGER.info("Self-test {}", full);
        } else {
            LOGGER.error("Self-test {}", full, t);
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            full = full + " | " + firstFrames(sw.toString());
        }
        if (result != null) {
            result.println(full);
        }
    }

    /** 异常栈的前几帧（一行）。 */
    private static String firstFrames(String trace) {
        String[] ls = trace.split("\\R");
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < ls.length && i <= 4; i++) {
            sb.append(ls[i].trim()).append(' ');
        }
        return sb.toString().trim();
    }

    /** 脚本结束：还在世界里就先退出世界（保存），等世界卸载完再停游戏。 */
    private void finish(Minecraft mc) {
        scriptedMouse = false;
        if (mc.level != null) {
            LOGGER.info("Self-test finished, leaving the world");
            WorldCommands.leaveWorld(mc);
            state = State.LEAVING;
            return;
        }
        stopGame(mc);
    }

    private void stopGame(Minecraft mc) {
        state = State.DONE;
        scriptedMouse = false;
        if (originalGuiScale != null && !originalGuiScale.equals(mc.options.guiScale().get())) {
            mc.options.guiScale().set(originalGuiScale); // 只恢复内存里的值，不保存选项
        }
        if (result != null) {
            result.println("DONE");
            result.close();
        }
        LOGGER.info("Self-test finished, stopping the game");
        mc.stop();
    }

    /** 执行一条命令，返回附加说明（可为 null）或 {@link Pending}（挂起，等它完成）；出错抛异常。 */
    private Object execute(Minecraft mc, String line) throws Exception {
        String[] a = line.split("\\s+");
        String cmd = a[0].toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "wait" -> {
                waitFrames = Math.max(0, intArg(a, 1)) - 1; // 这一帧本身算一帧
                return null;
            }
            case "window" -> {
                return windowCommand(mc, a);
            }
            case "scale" -> {
                int n = intArg(a, 1);
                mc.options.guiScale().set(n); // 只改内存，不保存
                mc.resizeDisplay();
                Window w = mc.getWindow();
                String note = "";
                if (n > 0 && w.getGuiScale() != n && n <= w.calculateScale(0, false)) {
                    // 原版在“强制使用 Unicode 字体”打开时把奇数缩放加 1（本机的整合包就是这样，scale 3 会变成 4）。
                    // 自检要看奇数缩放下的画面，所以直接给窗口设缩放并让当前界面重新排版（只到下次窗口大小变化为止）。
                    w.setGuiScale(n);
                    if (mc.screen != null) {
                        mc.screen.resize(mc, w.getGuiScaledWidth(), w.getGuiScaledHeight());
                    }
                    note = " (forced: vanilla gave a different scale, e.g. odd scale with forceUnicodeFont)";
                }
                return describe(mc) + note;
            }
            case "open" -> {
                if (a.length == 2 && a[1].equalsIgnoreCase("canvastest")) {
                    // 画布测试图（PlaceholderEditorUi，只在自检 jar 里），乐谱用 twinkle（声部列表、试奏音阶用）
                    mc.setScreen(new ScoreEditorScreen(InteractionHand.MAIN_HAND, null, 0, SampleScores.get("twinkle"),
                            PlaceholderEditorUi::new));
                    return describe(mc);
                }
                if (a.length != 3 || !a[1].equalsIgnoreCase("editor")) {
                    throw new IllegalArgumentException("usage: open editor <twinkle|grand|blank|long> | open canvastest");
                }
                mc.setScreen(new ScoreEditorScreen(InteractionHand.MAIN_HAND, null, 0, SampleScores.get(a[2])));
                return describe(mc);
            }
            case "move" -> {
                setMouse(dArg(a, 1), dArg(a, 2));
                screen(mc).mouseMoved(mouseX, mouseY);
                return null;
            }
            case "click" -> {
                setMouse(dArg(a, 1), dArg(a, 2));
                int b = intArg(a, 3), mods = a.length > 4 ? intArg(a, 4) : 0;
                pressModifiers(mc, mods);
                try {
                    boolean down = screen(mc).mouseClicked(mouseX, mouseY, b);
                    Screen s = mc.screen; // 点击可能关掉 / 换掉界面
                    boolean up = s != null && s.mouseReleased(mouseX, mouseY, b);
                    return "pressed=" + down + " released=" + up + " screen=" + screenName(mc);
                } finally {
                    releaseModifiers(mc, mods);
                }
            }
            case "drag" -> {
                // 第 7 个参数 hold：拖到终点后不松开（之后截图能看到拖动中的样子，再用 release 松开）
                double x1 = dArg(a, 1), y1 = dArg(a, 2), x2 = dArg(a, 3), y2 = dArg(a, 4);
                int b = intArg(a, 5), mods = a.length > 6 ? intArg(a, 6) : 0;
                boolean hold = a.length > 7 && a[7].equalsIgnoreCase("hold");
                pressModifiers(mc, mods);
                try {
                    setMouse(x1, y1);
                    screen(mc).mouseClicked(x1, y1, b);
                    double px = x1, py = y1;
                    for (int i = 1; i <= DRAG_STEPS; i++) {
                        double x = x1 + (x2 - x1) * i / DRAG_STEPS, y = y1 + (y2 - y1) * i / DRAG_STEPS;
                        screen(mc).mouseDragged(x, y, b, x - px, y - py);
                        px = x;
                        py = y;
                    }
                    setMouse(x2, y2);
                    if (!hold) {
                        screen(mc).mouseReleased(x2, y2, b);
                    }
                } finally {
                    releaseModifiers(mc, mods);
                }
                return hold ? "holding" : null;
            }
            case "release" -> {
                // 在当前脚本鼠标位置松开（接 drag ... hold）
                int b = a.length > 1 ? intArg(a, 1) : 0;
                ScoreEditorScreen.setHeldModifiersOverride(() -> 0);
                try {
                    return "released=" + screen(mc).mouseReleased(mouseX, mouseY, b);
                } finally {
                    ScoreEditorScreen.setHeldModifiersOverride(null);
                }
            }
            case "scroll" -> {
                setMouse(dArg(a, 1), dArg(a, 2));
                return "handled=" + screen(mc).mouseScrolled(mouseX, mouseY, dArg(a, 3));
            }
            case "key" -> {
                int key = intArg(a, 1), mods = a.length > 2 ? intArg(a, 2) : 0;
                int scan = GLFW.glfwGetKeyScancode(key);
                // 外壳报告的“此刻按着的修饰键”与这个按键事件一致（ScoreEditorScreen.heldModifiers），不看真实键盘
                ScoreEditorScreen.setHeldModifiersOverride(() -> mods);
                try {
                    boolean down = screen(mc).keyPressed(key, scan, mods);
                    Screen s = mc.screen;
                    boolean up = s != null && s.keyReleased(key, scan, mods);
                    return "pressed=" + down + " released=" + up + " screen=" + screenName(mc);
                } finally {
                    ScoreEditorScreen.setHeldModifiersOverride(null);
                }
            }
            case "type" -> {
                String text = line.substring(line.indexOf(' ') + 1);
                for (int i = 0; i < text.length(); ) {
                    int cp = text.codePointAt(i);
                    for (char ch : Character.toChars(cp)) {
                        screen(mc).charTyped(ch, 0);
                    }
                    i += Character.charCount(cp);
                }
                return null;
            }
            case "shot" -> {
                String name = a.length > 1 ? a[1] : "shot" + pc;
                Path out = dir.resolve("shots").resolve(name + ".png");
                try (NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    img.writeToFile(out);
                }
                return out + " " + describe(mc);
            }
            case "close" -> {
                screen(mc).onClose();
                return "screen=" + screenName(mc);
            }
            default -> {
                return worldCommand(mc, cmd, a, line);
            }
        }
    }

    /** GLFW 修饰键位 → 对应的左侧修饰键键码（Shift 340、Ctrl 341、Alt 342）。 */
    private static final int[][] MODIFIER_KEYS = {
            {GLFW.GLFW_MOD_SHIFT, GLFW.GLFW_KEY_LEFT_SHIFT},
            {GLFW.GLFW_MOD_CONTROL, GLFW.GLFW_KEY_LEFT_CONTROL},
            {GLFW.GLFW_MOD_ALT, GLFW.GLFW_KEY_LEFT_ALT}};

    /**
     * 像真实输入那样“按住修饰键”：依次发修饰键的 keyPressed（mods 累加，与 GLFW 一样包含刚按下的那个），
     * 并让编辑器外壳在接下来的鼠标事件里报告这些修饰键按着（{@link ScoreEditorScreen#setHeldModifiersOverride}）。
     * mods = 0 时只把外壳报告的状态固定为“没按”（不看真实键盘）。
     */
    private void pressModifiers(Minecraft mc, int mods) {
        ScoreEditorScreen.setHeldModifiersOverride(() -> mods);
        int held = 0;
        for (int[] mk : MODIFIER_KEYS) {
            if ((mods & mk[0]) != 0) {
                held |= mk[0];
                screen(mc).keyPressed(mk[1], GLFW.glfwGetKeyScancode(mk[1]), held);
            }
        }
    }

    /** 松开 {@link #pressModifiers} 按住的修饰键（倒序，mods 递减，与 GLFW 一样不含刚松开的那个），恢复外壳读真实键盘。 */
    private void releaseModifiers(Minecraft mc, int mods) {
        int held = mods;
        for (int i = MODIFIER_KEYS.length - 1; i >= 0; i--) {
            int[] mk = MODIFIER_KEYS[i];
            if ((mods & mk[0]) != 0) {
                held &= ~mk[0];
                Screen s = mc.screen;
                if (s != null) {
                    s.keyReleased(mk[1], GLFW.glfwGetKeyScancode(mk[1]), held);
                }
            }
        }
        ScoreEditorScreen.setHeldModifiersOverride(null);
    }

    /**
     * window：窗口大小请求是异步的（最小化 / 最大化中的窗口还要先还原），所以要等到帧缓冲真的变成要求的大小：
     * 每 {@link #WINDOW_RETRY_FRAMES} 帧重发一次，最多等 {@link #WINDOW_MAX_FRAMES} 帧，超时记 FAIL（附实际大小）。
     */
    private Pending windowCommand(Minecraft mc, String[] a) {
        Window w = mc.getWindow();
        if (w.isFullscreen()) {
            throw new IllegalStateException("window is fullscreen; not changing it");
        }
        int pw = intArg(a, 1), ph = intArg(a, 2);
        if (pw <= 0 || ph <= 0) {
            throw new IllegalArgumentException("bad window size");
        }
        long h = w.getWindow();
        String info = "was iconified=" + GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_ICONIFIED)
                + " maximized=" + GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_MAXIMIZED);
        requestWindowSize(w, pw, ph);
        timeout(3600); // 按帧数计超时
        int[] frames = {0};
        return m -> {
            Window win = m.getWindow();
            frames[0]++;
            if (win.getWidth() == pw && win.getHeight() == ph) {
                return info + " frames=" + frames[0] + " " + describe(m);
            }
            if (frames[0] >= WINDOW_MAX_FRAMES) {
                int[] ww = new int[1], wh = new int[1];
                GLFW.glfwGetWindowSize(win.getWindow(), ww, wh);
                throw new IllegalStateException("window did not reach the requested size: " + info
                        + " glfwWindowSize=" + ww[0] + "x" + wh[0] + " " + describe(m));
            }
            if (frames[0] % WINDOW_RETRY_FRAMES == 0) {
                requestWindowSize(win, pw, ph);
            }
            return null;
        };
    }

    private static void requestWindowSize(Window w, int pw, int ph) {
        long h = w.getWindow();
        if (GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_ICONIFIED) != 0 || GLFW.glfwGetWindowAttrib(h, GLFW.GLFW_MAXIMIZED) != 0) {
            GLFW.glfwRestoreWindow(h);
        }
        // 实测：游戏刚启动时 GLFW 记的窗口大小可能已经等于请求的大小、帧缓冲却还是旧的（854×480），
        // 这时同样大小的请求不会产生 resize 事件。先设成差 1 像素的大小，再设回请求的大小。
        int[] ww = new int[1], wh = new int[1];
        GLFW.glfwGetWindowSize(h, ww, wh);
        if (ww[0] == pw && wh[0] == ph) {
            GLFW.glfwSetWindowSize(h, pw + 1, ph + 1);
        }
        GLFW.glfwSetWindowSize(h, pw, ph);
    }

    /** 进世界之后用的命令（见 docs/notes/selftest-notes.md 的命令表）。 */
    private Object worldCommand(Minecraft mc, String cmd, String[] a, String line) throws Exception {
        switch (cmd) {
            case "world" -> {
                String name = a.length > 1 ? a[1]
                        : "st-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                WorldCommands.createWorld(mc, name);
                timeout(a.length > 2 ? dArg(a, 2) : 180);
                int[] settled = {0};
                return (Pending) m -> {
                    if (!WorldCommands.inWorld(m)) {
                        settled[0] = 0;
                        return null;
                    }
                    // 进世界后再等 20 帧（区块、物品栏同步）
                    return ++settled[0] < SETTLE_FRAMES ? null : "name=" + name + " player=" + m.player.getGameProfile().getName()
                            + " gameMode=" + m.gameMode.getPlayerMode() + " " + describe(m);
                };
            }
            case "leave" -> {
                WorldCommands.leaveWorld(mc);
                timeout(120);
                return (Pending) m -> m.level == null && m.screen instanceof net.minecraft.client.gui.screens.TitleScreen
                        ? describe(m) : null;
            }
            case "cmd" -> {
                return WorldCommands.command(mc, rest(line));
            }
            case "hold" -> {
                String item = a.length > 1 ? a[1] : null;
                if (item == null) {
                    throw new IllegalArgumentException("usage: hold <item> [snbt]");
                }
                String snbt = a.length > 2 ? rest(rest(line)) : null;
                String r = WorldCommands.hold(mc, item, snbt);
                timeout(10);
                return (Pending) m -> WorldCommands.clientHolds(m, item) ? r : null;
            }
            case "merged" -> {
                String title = a.length > 1 ? a[1] : "Merged";
                String r = WorldCommands.mergedScore(mc, title);
                timeout(10);
                return (Pending) m -> WorldCommands.clientHolds(m, "fifteen_key_ensemble:score") ? r : null;
            }
            case "use" -> {
                return WorldCommands.use(mc);
            }
            case "waitscreen" -> {
                String want = a.length > 1 ? a[1] : "none";
                timeout(a.length > 2 ? dArg(a, 2) : DEFAULT_WAIT_SEC);
                return (Pending) m -> screenName(m).equalsIgnoreCase(want) ? describe(m) : null;
            }
            case "waitver" -> {
                int want = intArg(a, 1);
                timeout(a.length > 2 ? dArg(a, 2) : DEFAULT_WAIT_SEC);
                return (Pending) m -> {
                    Integer v = WorldCommands.clientHeldInt(m, "ver");
                    return v != null && v == want ? "ver=" + v : null;
                };
            }
            case "held" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("full")) {
                    return WorldCommands.heldNbt(mc);
                }
                return WorldCommands.format(WorldCommands.heldFacts(mc));
            }
            case "expect" -> {
                Map<String, String> facts = WorldCommands.heldFacts(mc);
                StringBuilder bad = new StringBuilder();
                for (int i = 1; i < a.length; i++) {
                    int eq = a[i].indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("expect takes key=value pairs: " + a[i]);
                    }
                    String k = a[i].substring(0, eq), v = a[i].substring(eq + 1);
                    String actual = facts.get(k);
                    String shown = actual == null ? null : actual.replace(' ', '_');
                    if (!v.equals(shown)) {
                        bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(shown);
                    }
                }
                if (bad.length() > 0) {
                    throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                }
                return WorldCommands.format(facts);
            }
            case "sounds" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("reset")) {
                    mmSounds = 0;
                    lastSounds.clear();
                    soundCounts.clear();
                    soundVols.clear();
                    onsets.clear();
                }
                return "musicMakerSoundsStarted=" + mmSounds + " last=" + lastSounds + " engine=["
                        + mc.getSoundManager().getDebugString() + "]";
            }
            case "screen" -> {
                return describe(mc);
            }
            case "playstart" -> {
                mmSounds = 0;
                lastSounds.clear();
                return PlaybackCommands.start(mc, a, soundCounts);
            }
            case "playstop" -> {
                return PlaybackCommands.stop(mc);
            }
            case "playinfo" -> {
                return WorldCommands.format(PlaybackCommands.facts(mc));
            }
            case "expectplay" -> {
                Map<String, String> facts = PlaybackCommands.facts(mc);
                StringBuilder bad = new StringBuilder();
                for (int i = 1; i < a.length; i++) {
                    int eq = a[i].indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("expectplay takes key=value pairs: " + a[i]);
                    }
                    String k = a[i].substring(0, eq), v = a[i].substring(eq + 1);
                    if (!v.equals(facts.get(k))) {
                        bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(facts.get(k));
                    }
                }
                if (bad.length() > 0) {
                    throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                }
                return WorldCommands.format(facts);
            }
            case "playcheck" -> {
                return PlaybackCommands.check(soundCounts, a.length > 1 ? intArg(a, 1) : 2);
            }
            case "waitplay" -> {
                // 挂起到 expectplay 的条件成立（用于等区块卸载 / 重新跟踪）
                String[] want = java.util.Arrays.copyOfRange(a, 1, a.length);
                timeout(30);
                return (Pending) m -> {
                    Map<String, String> facts = PlaybackCommands.facts(m);
                    for (String kv : want) {
                        int eq = kv.indexOf('=');
                        if (!kv.substring(eq + 1).equals(facts.get(kv.substring(0, eq)))) {
                            return null;
                        }
                    }
                    return WorldCommands.format(facts);
                };
            }
            case "waitms" -> {
                long until = System.nanoTime() + (long) (dArg(a, 1) * 1e6);
                timeout(dArg(a, 1) / 1000 + 5);
                return (Pending) m -> System.nanoTime() >= until ? "" : null;
            }
            case "inventory" -> {
                return InventoryCommands.openCreative(mc);
            }
            case "tab" -> {
                return InventoryCommands.selectTab(mc, a.length > 1 ? a[1] : "xercamusic");
            }
            case "hoveritem" -> {
                double[] p = InventoryCommands.slotOf(mc, a.length > 1 ? a[1] : "fifteen_key_ensemble:score",
                        a.length > 2 ? a[2] : "first");
                setMouse(p[0], p[1]);
                screen(mc).mouseMoved(mouseX, mouseY);
                return "mouse=" + (int) p[0] + "," + (int) p[1] + " "
                        + InventoryCommands.neighbors(mc, a.length > 1 ? a[1] : "fifteen_key_ensemble:score");
            }
            // ---- 合奏音乐盒（MusicBoxCommands） ----
            case "boxplace" -> {
                return MusicBoxCommands.place(mc, a);
            }
            case "boxopen" -> {
                return MusicBoxCommands.open(mc);
            }
            case "boxput" -> {
                return MusicBoxCommands.put(mc, a);
            }
            case "boxhover" -> {
                // 鼠标移到菜单格 n 的中心（看悬停提示）
                double[] p = MusicBoxCommands.slotCenter(mc, intArg(a, 1));
                setMouse(p[0], p[1]);
                screen(mc).mouseMoved(mouseX, mouseY);
                return "mouse=" + (int) p[0] + "," + (int) p[1];
            }
            case "boxclick" -> {
                // 真实点击菜单格 n（经容器界面的 slotClicked → 发格子点击包），键默认左键
                double[] p = MusicBoxCommands.slotCenter(mc, intArg(a, 1));
                int b = a.length > 2 ? intArg(a, 2) : 0;
                setMouse(p[0], p[1]);
                boolean down = screen(mc).mouseClicked(mouseX, mouseY, b);
                Screen s = mc.screen;
                boolean up = s != null && s.mouseReleased(mouseX, mouseY, b);
                return "pressed=" + down + " released=" + up + " carried="
                        + (mc.player == null ? "?" : mc.player.containerMenu.getCarried().getItem());
            }
            case "boxorig" -> {
                return MusicBoxCommands.placeOriginal(mc, a);
            }
            case "boxpower" -> {
                return MusicBoxCommands.power(mc, a);
            }
            case "boxbutton" -> {
                // 真实点击控制按钮 play | pause | stop | loop | sync（默认 play；经按钮控件发容器按钮包）
                double[] p = MusicBoxCommands.buttonCenter(mc, MusicBoxCommands.buttonIndex(a.length > 1 ? a[1] : "play"));
                setMouse(p[0], p[1]);
                if (a.length > 2 && a[2].equalsIgnoreCase("hover")) {
                    screen(mc).mouseMoved(mouseX, mouseY); // 只悬停（看提示），不点
                    return "hover mouse=" + (int) p[0] + "," + (int) p[1];
                }
                boolean down = screen(mc).mouseClicked(mouseX, mouseY, 0);
                Screen s = mc.screen;
                boolean up = s != null && s.mouseReleased(mouseX, mouseY, 0);
                return "pressed=" + down + " released=" + up + " mouse=" + (int) p[0] + "," + (int) p[1];
            }
            case "boxslider" -> {
                // boxslider <声部从1起> <百分数> [hover]：点（或只悬停）滑条上该百分数的位置
                double[] p = MusicBoxCommands.sliderPoint(mc, intArg(a, 1), intArg(a, 2));
                setMouse(p[0], p[1]);
                if (a.length > 3 && a[3].equalsIgnoreCase("hover")) {
                    screen(mc).mouseMoved(mouseX, mouseY);
                    return "hover mouse=" + (int) p[0] + "," + (int) p[1];
                }
                boolean down = screen(mc).mouseClicked(mouseX, mouseY, 0);
                Screen s = mc.screen;
                boolean up = s != null && s.mouseReleased(mouseX, mouseY, 0);
                return "pressed=" + down + " released=" + up + " mouse=" + (int) p[0] + "," + (int) p[1];
            }
            case "boxswitch" -> {
                // boxswitch <声部从1起> [hover]：点（或只悬停）该声部的开关
                double[] p = MusicBoxCommands.switchPoint(mc, intArg(a, 1));
                setMouse(p[0], p[1]);
                if (a.length > 2 && a[2].equalsIgnoreCase("hover")) {
                    screen(mc).mouseMoved(mouseX, mouseY);
                    return "hover mouse=" + (int) p[0] + "," + (int) p[1];
                }
                boolean down = screen(mc).mouseClicked(mouseX, mouseY, 0);
                Screen s = mc.screen;
                boolean up = s != null && s.mouseReleased(mouseX, mouseY, 0);
                return "pressed=" + down + " released=" + up + " mouse=" + (int) p[0] + "," + (int) p[1];
            }
            case "boxpage" -> {
                return MusicBoxCommands.page(mc, intArg(a, 1));
            }
            case "soundvolcmp" -> {
                // soundvolcmp <乐器A> <乐器B> <最小%> <最大%>：A 的最大音量 / B 的最大音量（百分数）在范围内
                return MusicBoxCommands.soundVolCmp(soundVols, a);
            }
            case "soundvolinfo" -> {
                return MusicBoxCommands.soundVolInfo(soundVols);
            }
            case "onsetgaps" -> {
                return MusicBoxCommands.onsetGaps(onsets, a);
            }
            case "onsetcount" -> {
                return MusicBoxCommands.onsetCount(onsets, a);
            }
            case "boxinfo" -> {
                return WorldCommands.format(MusicBoxCommands.facts(mc));
            }
            case "expectbox" -> {
                Map<String, String> facts = MusicBoxCommands.facts(mc);
                StringBuilder bad = new StringBuilder();
                for (int i = 1; i < a.length; i++) {
                    int eq = a[i].indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("expectbox takes key=value pairs: " + a[i]);
                    }
                    String k = a[i].substring(0, eq), v = a[i].substring(eq + 1);
                    if (!v.equals(facts.get(k))) {
                        bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(facts.get(k));
                    }
                }
                if (bad.length() > 0) {
                    throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                }
                return WorldCommands.format(facts);
            }
            // ---- 编辑器状态（EditorCommands，反射读界面逻辑的字段） ----
            case "editorbtn" -> {
                // editorbtn <play|pause|stop|loop|save> [hover]：点（或只悬停）底栏的按钮
                double[] p = EditorCommands.buttonCenter(mc, a[1]);
                setMouse(p[0], p[1]);
                if (a.length > 2 && a[2].equalsIgnoreCase("hover")) {
                    screen(mc).mouseMoved(mouseX, mouseY);
                    return "hover mouse=" + (int) p[0] + "," + (int) p[1];
                }
                boolean down = screen(mc).mouseClicked(mouseX, mouseY, 0);
                Screen s = mc.screen;
                boolean up = s != null && s.mouseReleased(mouseX, mouseY, 0);
                return "pressed=" + down + " released=" + up + " mouse=" + (int) p[0] + "," + (int) p[1];
            }
            case "editorinfo" -> {
                return WorldCommands.format(EditorCommands.facts(mc));
            }
            case "expecteditor" -> {
                Map<String, String> facts = EditorCommands.facts(mc);
                StringBuilder bad = new StringBuilder();
                for (int i = 1; i < a.length; i++) {
                    int eq = a[i].indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("expecteditor takes key=value pairs: " + a[i]);
                    }
                    String k = a[i].substring(0, eq), v = a[i].substring(eq + 1);
                    if (!v.equals(facts.get(k))) {
                        bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(facts.get(k));
                    }
                }
                if (bad.length() > 0) {
                    throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                }
                return WorldCommands.format(facts);
            }
            case "soundset" -> {
                return MusicBoxCommands.soundSet(soundCounts, a);
            }
            // ---- 手持演奏（HandPlayCommands） ----
            case "handoff" -> {
                String what = a.length > 1 ? a[1] : "score3";
                String r = HandPlayCommands.offhand(mc, what);
                timeout(10);
                return (Pending) m -> HandPlayCommands.clientOffhandIs(m, what) ? r : null;
            }
            case "slot" -> {
                return HandPlayCommands.selectSlot(mc, intArg(a, 1));
            }
            case "handinfo" -> {
                return WorldCommands.format(HandPlayCommands.facts(mc));
            }
            case "expecthand" -> {
                Map<String, String> facts = HandPlayCommands.facts(mc);
                StringBuilder bad = new StringBuilder();
                for (int i = 1; i < a.length; i++) {
                    int eq = a[i].indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("expecthand takes key=value pairs: " + a[i]);
                    }
                    String k = a[i].substring(0, eq), v = a[i].substring(eq + 1);
                    if (!v.equals(facts.get(k))) {
                        bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(facts.get(k));
                    }
                }
                if (bad.length() > 0) {
                    throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                }
                return WorldCommands.format(facts);
            }
            case "waithand" -> {
                String[] want = java.util.Arrays.copyOfRange(a, 1, a.length);
                timeout(15);
                return (Pending) m -> {
                    Map<String, String> facts = HandPlayCommands.facts(m);
                    for (String kv : want) {
                        int eq = kv.indexOf('=');
                        if (!kv.substring(eq + 1).equals(facts.get(kv.substring(0, eq)))) {
                            return null;
                        }
                    }
                    return WorldCommands.format(facts);
                };
            }
            case "handcheck" -> {
                return HandPlayCommands.check(mc, soundCounts, intArg(a, 1), a.length > 2 ? intArg(a, 2) : 2);
            }
            // ---- 合奏节拍器（MetronomeCommands） ----
            case "mtplace" -> {
                return MetronomeCommands.place(mc, a);
            }
            case "mtuse" -> {
                return MetronomeCommands.use(mc, a.length > 1 && a[1].equals("sneak"));
            }
            case "mtlook" -> {
                return MetronomeCommands.look(mc);
            }
            case "mtinfo" -> {
                return WorldCommands.format(MetronomeCommands.facts(mc));
            }
            case "expectmt", "waitmt" -> {
                String[] want = java.util.Arrays.copyOfRange(a, 1, a.length);
                if (cmd.equals("expectmt")) {
                    Map<String, String> facts = MetronomeCommands.facts(mc);
                    String bad = MetronomeCommands.mismatch(facts, want);
                    if (bad != null) {
                        throw new AssertionError("mismatch:" + bad + " | " + WorldCommands.format(facts));
                    }
                    return WorldCommands.format(facts);
                }
                timeout(15);
                return (Pending) m -> {
                    Map<String, String> facts = MetronomeCommands.facts(m);
                    return MetronomeCommands.mismatch(facts, want) == null ? WorldCommands.format(facts) : null;
                };
            }
            case "mtonsets" -> {
                return MetronomeCommands.onsets(onsets, a);
            }
            default -> throw new IllegalArgumentException("unknown command: " + cmd);
        }
    }

    /** 去掉第一个词后的剩余部分。 */
    private static String rest(String s) {
        String t = s.trim();
        int sp = t.indexOf(' ');
        return sp < 0 ? "" : t.substring(sp + 1).trim();
    }

    private void setMouse(double x, double y) {
        mouseX = x;
        mouseY = y;
    }

    private static Screen screen(Minecraft mc) {
        Screen s = mc.screen;
        if (s == null) {
            throw new IllegalStateException("no screen is open");
        }
        return s;
    }

    static String screenName(Minecraft mc) {
        return mc.screen == null ? "none" : mc.screen.getClass().getSimpleName();
    }

    private static String describe(Minecraft mc) {
        Window w = mc.getWindow();
        return "fb=" + w.getWidth() + "x" + w.getHeight() + " guiScale=" + w.getGuiScale() + " gui="
                + w.getGuiScaledWidth() + "x" + w.getGuiScaledHeight() + " screen=" + screenName(mc);
    }

    private static int intArg(String[] a, int i) {
        if (i >= a.length) {
            throw new IllegalArgumentException("missing argument " + i);
        }
        return Integer.parseInt(a[i]);
    }

    private static double dArg(String[] a, int i) {
        if (i >= a.length) {
            throw new IllegalArgumentException("missing argument " + i);
        }
        return Double.parseDouble(a[i]);
    }
}
