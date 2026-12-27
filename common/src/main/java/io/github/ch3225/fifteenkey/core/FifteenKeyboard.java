package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.core.follow.FollowRewards;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 十五键演奏界面的全部逻辑：布局、键位、音域（钢琴键条 + 调式表盘）、绘制。
 * 不依赖任何 Minecraft 类，各版本的 Screen 只负责把输入转发进来、提供 {@link KeyboardCanvas}。
 *
 * <p>音域用一个整数 {@code pos} 表示：第一个键（1）对应的原 mod 按键编号（MIDI 音高 = pos + 21）。
 * 十五键下方的钢琴键条（{@link PianoStrip}）标出 15 个键落在哪些琴键上，左右拖按整八度移动 pos、保持调不变；
 * 调式表盘按半音移动 pos（表盘上的 C 就是真实音名 C），顺时针转过 B→C 相当于升一个八度；
 * 到达上下限后转不动，15 个键始终都在乐器音域内。离上下限近时表盘上出现边界。
 * 有谱子时，表盘外圈上有一颗珠子标出谱子现在是什么调；“定位”按钮（或 F 键）把 15 个键移到这个调、最合适的八度
 * （{@link FollowTrack#home}）；15 个键不在那个位置时，琴键条上用一个很淡的灰框把它标出来。</p>
 *
 * <p>两个开关，默认都关，游戏运行期间记住，只有按钮、没有快捷键（空着的字母键都挨着音键，演奏时容易碰到）。
 * “超出音域”：15 个键可以移到乐器音域外面，只要还有一个键在音域内；够不着的键不出声、变暗、不判定。
 * “跟随转调”（有谱子时才有）：15 个键一直在谱子建议的位置，谱子转调时自动移过去；
 * 谱子里每个音归哪个键，按那个音自己所在的那一段来算，所以转调之前就看得到转调之后该按哪个键。自己动手挪位置就关掉它。</p>
 *
 * <p>动画见 {@link DialMotion} 和 {@link PianoStrip}。</p>
 *
 * <p>快捷键（决策 #45）都在左手，右手不用离开十五个音键：A / D 低、高一个八度（[ ] 同），W / S 调升、降半音，
 * F 回到谱子建议的位置，Shift+F 回到默认的 1 = C4；放自己的谱子时空格播放 / 暂停、R 从头、T 实时 / 练习；
 * 有谱子时 Z / X 换上一个、下一个声部。</p>
 *
 * <p>从上到下：一行跟弹控件（{@link FollowBar}）和进度条；中间十五个按钮；瀑布流；钢琴键条贴着最下面，
 * 表盘紧挨在琴键条左边（两样都是用来挪十五个键的）。
 * 右边是音量（{@link #setVolume}）和周围的演奏（{@link Neighbors}、{@link NeighborPanel}）。
 * 跟弹的状态在 {@link FollowSession}，提示画法在 {@link FollowPainter}，按下的特效在 {@link KeyEffects}。
 * 按钮大小按窗口算，保证不溢出；有没有谱子布局都不变，免得弹到一半按钮跳走。</p>
 */
public final class FifteenKeyboard {
    /** 实际发声由原 Music Maker Mod 完成（通过 {@link XercaBridge}）。 */
    public interface Sound {
        /** @param volume 0..1；自己和别人听到的都是这个音量 */
        void play(int noteId, float volume);

        void stop(int noteId);
    }

    public enum Action {
        /** 没有点到任何界面元素。 */
        NONE,
        /** 已处理。 */
        HANDLED,
        /** 点了“普通模式”按钮，Screen 应切回原版界面。 */
        SWITCH_TO_NORMAL
    }

    // ---- 记忆（整个游戏运行期间有效）；-1 = 还没记过 ----
    private static int rememberedPos = -1;
    /** 自己乐器的音量（百分数）。Music Maker 自己的界面固定用 80。 */
    private static int volume = 80;
    /** 两个开关刚进游戏时的状态：都开着（决策 #64）。 */
    static final boolean BEYOND_AT_START = true;
    static final boolean TRACKING_AT_START = true;
    /** “超出音域”开着。 */
    private static boolean beyond = BEYOND_AT_START;
    /** “跟随转调”开着；没有谱子时不起作用。 */
    private static boolean tracking = TRACKING_AT_START;

    // ---- 尺寸（GUI 单位）----
    private static final int MARGIN = 6;
    /** 按钮之间的间距是按钮边长的几分之几。 */
    private static final double SPACING = 0.2;
    /** 画出来的按钮比点击范围小一圈。 */
    private static final double BUTTON_FILL = 0.935;
    private static final int MIN_BUTTON = 22;
    private static final int MAX_BUTTON = 130;
    /** 表盘最多和"瀑布流 + 琴键条"一样高；为了让琴键宽一点，可以缩到这个高度的几分之几。 */
    private static final double DIAL_SHRINK = 0.8;
    private static final int MIN_DIAL = 36;
    private static final int MAX_DIAL = 130;
    /** 表盘和琴键条之间。 */
    private static final int DIAL_GAP = 8;
    /** 琴键条和瀑布流占窗口高度的几分之几，以及上下限。 */
    private static final double PIANO_SCALE = 0.10;
    private static final int MIN_PIANO_H = 20;
    private static final int MAX_PIANO_H = 48;
    private static final double FALL_SCALE = 0.17;
    private static final int MIN_FALL_H = 32;
    private static final int MAX_FALL_H = 120;
    private static final int MIN_WHITE_W = 3;
    private static final int MAX_WHITE_W = 18;
    /** 琴键条下方的八度标记（C1、C2……）占的高度；窗口矮时不画。 */
    private static final int PIANO_LABEL_H = 11;
    private static final int LABEL_MIN_HEIGHT = 300;

    private static final int NOTE_COLS = 5;
    private static final int NOTE_ROWS = 3;
    private static final int NOTE_COUNT = 15;
    private static final int TOTAL_NOTES = 96;

    /** 按钮 0~14 相对 pos 的半音偏移：1~7、高八度 1~7、再高八度的 1（大调音阶）。 */
    private static final int[] NOTE_OFFSETS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    /** GLFW 键码（与 ASCII 相同）：Y U I O P / H J K L ; / N M , . / */
    private static final int[] NOTE_KEYS = {89, 85, 73, 79, 80, 72, 74, 75, 76, 59, 78, 77, 44, 46, 47};
    private static final String[] NOTE_KEY_NAMES = {"Y", "U", "I", "O", "P", "H", "J", "K", "L", ";", "N", "M", ",", ".", "/"};
    private static final String[] DEGREE_NAMES = {"1", "2", "3", "4", "5", "6", "7"};
    private static final String[] KEY_NAMES = {"C", "#C", "D", "#D", "E", "F", "#F", "G", "#G", "A", "#A", "B"};

    private static final int KEY_A = 65;
    private static final int KEY_D = 68;
    private static final int KEY_W = 87;
    private static final int KEY_S = 83;
    private static final int KEY_LEFT_BRACKET = 91;
    private static final int KEY_RIGHT_BRACKET = 93;
    private static final int KEY_SPACE = 32;
    private static final int KEY_F = 70;
    private static final int KEY_R = 82;
    private static final int KEY_T = 84;
    private static final int KEY_Z = 90;
    private static final int KEY_X = 88;
    /** GLFW 的修饰键位。 */
    private static final int MOD_SHIFT = 1;

    private static final int TOGGLE_W = 64;
    private static final int TOGGLE_H = FollowBar.ROW_H;
    /** 音量滑条在“普通模式”按钮下面，和它一样宽。 */
    private static final int VOLUME_Y = MARGIN + TOGGLE_H + 3;
    private static final int VOLUME_H = 11;
    private static final int VOLUME_STEP = 5;
    /** 写不下“超出音域”几个字时，缩成表盘左上角外面的一个小图标。 */
    private static final int BEYOND_ICON = 11;
    /** 表盘上方那行快捷键说明离表盘顶多高。 */
    private static final int HINT_RISE = 13;

    private enum Drag { NONE, BUTTON, PIANO, DIAL, VOLUME }

    private final Sound sound;
    private final int minOct;
    private final int maxOct;
    /** 乐器能发声的最低/最高按键编号（与原版界面一致：minOctave*12 ~ (maxOctave+1)*12-1；编号 0 是 A0，不是 C）。 */
    private final int lowNote;
    private final int highNote;
    /** pos 的上限：保证最高的键（pos + 24）仍在乐器音域内。“超出音域”开着时见 {@link #topPos}。 */
    private final int maxPos;

    /** 第 i 个键正在响（键盘或鼠标按着）。 */
    private final boolean[] notePressed = new boolean[NOTE_COUNT];
    /** 第 i 个键是否被键盘按着（鼠标按着的键记在 mouseHeld）。 */
    private final boolean[] keyDown = new boolean[NOTE_COUNT];
    private final int[] notePlaying = new int[NOTE_COUNT];
    /** 自动移位时被断掉的键：手还按着，松开之前不再响（键盘连发、鼠标微动都会再报一次按下）。 */
    private final boolean[] cut = new boolean[NOTE_COUNT];
    /** 每个音被几个按钮按住；松开一个不会把另一个掐断。 */
    private final int[] holds = new int[TOTAL_NOTES];

    private int pos;
    private Drag drag = Drag.NONE;
    private int mouseHeld = -1;
    /** 开始拖钢琴键条时的八度和鼠标横坐标。 */
    private int grabOct;
    private double grabX;
    /** 拖琴键条时超出可用八度多少个（右边为正），0 = 没超出。 */
    private int pianoOver;
    /** 转表盘时鼠标指着的位置（可以超出上下限；与鼠标方向始终相差整圈）。 */
    private int dialAim;
    /** dialAim 超出上限（正）或下限（负）多少，0 = 没超出。 */
    private int dialOver;
    private final DialMotion motion;
    LongSupplier clock = System::nanoTime; // 测试里换成假时钟

    // ---- 布局（缩放后）----
    private final PianoStrip piano = new PianoStrip(NOTE_OFFSETS);
    private int width;
    private int height;
    private int button;
    private int spacing;
    private int dial;
    private int left;
    private int dialX;
    private int dialY;
    private int gridY;
    /** 画出来的按钮：半边长、圆角半径，和取边界点用的角度（见 {@link Mesh#rimAngles}）。 */
    private double half;
    private double corner;
    private double[] rim = new double[0];
    private int fallTop;
    /** 跟弹提示现在有多明显 0..1，淡入淡出各 {@link #HINT_FADE} 秒。 */
    private double hints;
    private static final double HINT_FADE = 0.2;
    private int fallBottom;
    private boolean pianoLabels;
    /** “超出音域”按钮，每次画的时候算好，点击时用。 */
    private int beyondX;
    private int beyondY;
    private int beyondW;
    private int beyondH;

    // ---- 跟弹 ----
    final FollowSession session = new FollowSession();
    private final FollowBar bar = new FollowBar(session, this::goHome, () -> tracking, this::toggleTracking);
    /** 谱子放到现在这里时 15 个键该在哪；没有谱子时 null。 */
    private FollowTrack.Home home;
    private final KeyEffects effects = new KeyEffects(NOTE_COUNT);
    private final Neighbors neighbors = new Neighbors(NOTE_COUNT);
    private final NeighborPanel panel = new NeighborPanel(neighbors, session);
    private final Mesh mesh = new Mesh();
    private FollowHost host;
    private Supplier<List<SheetRef>> sheetSource = List::of;
    private ClassLoader sheetLoader;
    private long lastFrame;
    private boolean framed;

    public FifteenKeyboard(Sound sound, int minOctave, int maxOctave) {
        this.sound = sound;
        this.minOct = minOctave;
        this.maxOct = Math.max(minOctave, maxOctave);
        this.lowNote = minOct * 12;
        this.highNote = Math.min(TOTAL_NOTES - 1, (maxOct + 1) * 12 - 1);
        this.maxPos = Math.max(lowNote, highNote - NOTE_OFFSETS[NOTE_COUNT - 1]);
        this.pos = rememberedPos < 0 ? fitPos(DEFAULT_POS) : fitPos(rememberedPos, bottomPos(), topPos());
        this.motion = new DialMotion(bottomPos(), topPos(), pos);
        Arrays.fill(notePlaying, -1);
    }

    // ---- 音高换算 ----
    /**
     * 原 mod 的按键编号 id 对应的 MIDI 音高 = id + 21（IItemInstrument.MIN_NOTE；id 0 = A0）。
     * 注意：本类的 pos 是按键编号；core.sheet（如 KeyMapping）用的是 MIDI 音高，对接时要传 pos + 21。
     */
    private static final int MIDI_OFFSET = 21;
    /** 默认的位置：1 = C4。 */
    private static final int DEFAULT_POS = 60 - MIDI_OFFSET;

    /** pos（按键编号）所在的 MIDI 八度序号（以 C 为起点；科学音高记号的八度 = 返回值 - 1，C4 = MIDI 60）。 */
    private static int midiOct(int p) {
        return Math.floorDiv(p + MIDI_OFFSET, 12);
    }

    /** 第 oct 个 MIDI 八度里、调 key（0 = C）的 1 所对应的按键编号。 */
    private static int toPos(int oct, int key) {
        return oct * 12 + key - MIDI_OFFSET;
    }

    private int minO() {
        return midiOct(bottomPos());
    }

    private int maxO() {
        return midiOct(topPos());
    }

    // =========================================================== 布局

    public void layout(int screenWidth, int screenHeight) {
        this.width = screenWidth;
        this.height = screenHeight;
        bar.layout(MARGIN, MARGIN, toggleX() - 8 - MARGIN, screenHeight);

        // 最下面一组：左边表盘，右边琴键条（尽量长），琴键条上面是瀑布流
        pianoLabels = screenHeight >= LABEL_MIN_HEIGHT;
        int pianoH = clamp(screenHeight * PIANO_SCALE, MIN_PIANO_H, MAX_PIANO_H);
        int pianoY = screenHeight - MARGIN - (pianoLabels ? PIANO_LABEL_H : 0) - pianoH;
        fallBottom = pianoY - 1;
        fallTop = fallBottom - clamp(screenHeight * FALL_SCALE, MIN_FALL_H, MAX_FALL_H);
        int blockH = pianoY + pianoH - fallTop;
        int room = screenWidth - MARGIN * 2 - DIAL_GAP;
        int whiteW = clamp((room - blockH * DIAL_SHRINK) / PianoStrip.WHITE_COUNT, MIN_WHITE_W, MAX_WHITE_W);
        int stripW = PianoStrip.WHITE_COUNT * whiteW;
        dial = clamp(Math.min(blockH, room - stripW), MIN_DIAL, MAX_DIAL);
        dialX = (screenWidth - dial - DIAL_GAP - stripW) / 2;
        dialY = pianoY + pianoH - dial;
        piano.layout(dialX + dial + DIAL_GAP, pianoY, pianoH, whiteW);

        // 中间剩下的地方给十五个按钮
        int top = MARGIN + FollowBar.HEIGHT + 4;
        int availH = fallTop - 2 - top;
        button = clamp(availH / (NOTE_ROWS + (NOTE_ROWS - 1) * SPACING), MIN_BUTTON, MAX_BUTTON);
        while (button > MIN_BUTTON && gridWidth(button) + 2 * MARGIN > screenWidth) {
            button--;
        }
        spacing = spacing(button);
        half = button * BUTTON_FILL / 2;
        corner = half * 0.44;
        rim = Mesh.rimAngles(half, corner);
        effects.layout((button + spacing) / (half * 2), corner / (half * 2));
        int gridH = NOTE_ROWS * button + (NOTE_ROWS - 1) * spacing;
        left = (screenWidth - gridWidth(button)) / 2;
        gridY = top + Math.max(0, (availH - gridH) / 2);
        panel.layout(left + gridWidth(button) + 8, screenWidth - MARGIN, VOLUME_Y + VOLUME_H + 6, fallTop - 4);
    }

    private static int clamp(double v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, (int) v));
    }

    private static int spacing(int button) {
        return Math.max(3, (int) Math.round(button * SPACING));
    }

    private static int gridWidth(int button) {
        return NOTE_COLS * button + (NOTE_COLS - 1) * spacing(button);
    }

    private int noteX(int id) {
        return left + (id % NOTE_COLS) * (button + spacing);
    }

    private int noteY(int id) {
        return gridY + (id / NOTE_COLS) * (button + spacing);
    }

    private int toggleX() {
        return width - TOGGLE_W - MARGIN;
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 0~14 音符键，-1 无。 */
    private int buttonAt(double mx, double my) {
        for (int i = 0; i < NOTE_COUNT; i++) {
            if (inside(mx, my, noteX(i), noteY(i), button, button)) {
                return i;
            }
        }
        return -1;
    }

    // ---- 钢琴键条：左低右高，一次移动一个八度 ----
    /** 按在范围框里：抓住它开始拖。按在框外：先把范围移到离鼠标最近的可用八度，再从那里开始拖。 */
    private void grabPiano(double mx) {
        if (!piano.inSpan(mx, pos)) {
            int before = midiOct(pos);
            int best = before;
            for (int oct = minO(); oct <= maxO(); oct++) {
                if (octaveAllowed(oct) && distanceTo(mx, oct) < distanceTo(mx, best)) {
                    best = oct;
                }
            }
            moveToOctave(best);
            if (best == before) { // 那一侧已经没有能去的八度
                piano.bump.hit(mx > piano.spanCenter(pos) ? 1 : -1);
            }
        }
        grabOct = midiOct(pos);
        grabX = mx;
        pianoOver = 0;
    }

    private double distanceTo(double mx, int oct) {
        return Math.abs(mx - piano.spanCenter(toPos(oct, key())));
    }

    private void dragPiano(double mx) {
        int over = moveToOctave(grabOct + (int) Math.round((mx - grabX) / piano.octaveWidth()));
        if (over != 0 && Integer.signum(over) != Integer.signum(pianoOver)) {
            piano.bump.hit(Integer.signum(over));
        }
        pianoOver = over;
        piano.bump.push(over);
    }

    /** 保持当前调，移到第 want 个八度；那里超出音域时停在离它最近的可用八度，返回还差几个八度（左边为负）。 */
    private int moveToOctave(int want) {
        int oct = want;
        int cur = midiOct(pos);
        while (oct != cur && !octaveAllowed(oct)) { // 当前所在的八度一定可用，所以循环必然停下
            oct += oct > cur ? -1 : 1;
        }
        if (oct != cur) {
            moveByHand(toPos(oct, key()));
        }
        return want - oct;
    }

    /** 在当前调下切到第 oct 个八度后，是否还在能去的范围里。 */
    private boolean octaveAllowed(int oct) {
        int target = toPos(oct, key());
        return target == clampPos(target);
    }

    // ---- 表盘：正上方 = C，顺时针每格一个半音 ----
    private double dialCx() {
        return dialX + dial / 2.0;
    }

    private double dialCy() {
        return dialY + dial / 2.0;
    }

    private boolean onDial(double mx, double my) {
        double dx = mx - dialCx();
        double dy = my - dialCy();
        double r = dial / 2.0 + 4;
        return dx * dx + dy * dy <= r * r;
    }

    /** 鼠标所在方向对应的刻度 0..11。 */
    private int dialStepAt(double mx, double my) {
        double angle = Math.toDegrees(Math.atan2(mx - dialCx(), dialCy() - my)); // 正上方 0°，顺时针为正
        return Math.floorMod((int) Math.round(angle / 30.0), 12);
    }

    /** 鼠标离表盘圆心太近时方向不可靠（稍微一动就差半圈），不处理。 */
    private boolean inDialDeadZone(double mx, double my) {
        double dx = mx - dialCx();
        double dy = my - dialCy();
        double r = dial / 6.0;
        return dx * dx + dy * dy < r * r;
    }

    private void pressDial(double mx, double my) {
        dialAim = pos;
        dialOver = 0;
        turnDialTo(mx, my);
    }

    /**
     * 点或拖表盘：按最近方向转到鼠标所指的刻度；跨过 B→C 时自动升/降八度。
     * 超出上下限时停在最后一个能到的刻度，并播放"拧不动"的动画。鼠标超出了多少会一直记着，
     * 所以按住绕到表盘另一边也不会突然跳过去，要转回来才会动。
     */
    private void turnDialTo(double mx, double my) {
        if (inDialDeadZone(mx, my)) {
            return;
        }
        int bottom = bottomPos();
        int top = topPos();
        int d = Math.floorMod(dialStepAt(mx, my) - (dialAim + MIDI_OFFSET), 12);
        if (d > 6 || d == 6 && dialAim + 6 > top) { // 正对面两边一样远：往转得动的那边
            d -= 12;
        }
        dialAim += d;
        // 超出一整圈以上没有意义，去掉整圈（方向不变，仍在界外）
        while (dialAim > top + 11) {
            dialAim -= 12;
        }
        while (dialAim < bottom - 11) {
            dialAim += 12;
        }
        int over = dialAim > top ? dialAim - top : Math.min(0, dialAim - bottom);
        if (over != 0 && Integer.signum(over) != Integer.signum(dialOver)) {
            motion.bump.hit(Integer.signum(over));
            piano.bump.hit(Integer.signum(over));
        }
        dialOver = over;
        motion.bump.push(over);
        piano.bump.push(over);
        moveByHand(dialAim);
    }

    // =========================================================== 绘制

    public void render(KeyboardCanvas c, int mouseX, int mouseY) {
        long now = clock.getAsLong();
        double dt = framed ? Math.max(0, (now - lastFrame) / 1e9) : 0;
        lastFrame = now;
        framed = true;
        follow(now, dt);

        if ((KeyboardTheme.BACKDROP_COLOR >>> 24) != 0) {
            c.fill(0, 0, width, height, KeyboardTheme.BACKDROP_COLOR);
        }
        if (session.track() != null) {
            FollowPainter.waterfall(mesh, session, piano, this::slotOf, this::playable, hints, fallTop, fallBottom, c.pixel());
            mesh.flush(c, false);
        }
        piano.render(c, now, pos, home == null ? -1 : home.position(), notePressed, lowNote, highNote, pianoLabels);
        renderDial(c, now);
        effects.renderRipples(c, mesh, center, half * 2);
        for (int i = 0; i < NOTE_COUNT; i++) {
            FollowPainter.button(mesh, session, this::slotOf, i, playable(pos + NOTE_OFFSETS[i]), center.x(i), center.y(i),
                    half, corner, rim, KeyboardTheme.NOTE_ARGB[i % 7] & 0xFFFFFF, hints, effects.press(i), effects.glow(i), c.pixel());
        }
        neighbors.render(mesh, center, half * 2, c.pixel());
        mesh.flush(c, false);
        effects.renderFinale(c, mesh, center, half, corner, rim);
        for (int i = 0; i < NOTE_COUNT; i++) {
            drawLabels(c, i);
        }
        effects.renderHits(c, mesh, center, half * 2);

        bar.render(c, mesh, mouseX, mouseY);
        drawWidget(c, toggleX(), MARGIN, TOGGLE_W, TOGGLE_H, c.translate("fifteen_key_ensemble.toggle_normal"), mouseX, mouseY);
        drawVolume(c, mouseX, mouseY);
        drawBeyond(c, mouseX, mouseY);
        panel.render(c, mesh, mouseX, mouseY);
        bar.renderMenu(c, mouseX, mouseY);
    }

    private boolean overVolume(double mx, double my) {
        return inside(mx, my, toggleX(), VOLUME_Y, TOGGLE_W, VOLUME_H);
    }

    private void setVolume(double percent) {
        volume = (int) Math.round(Math.max(0, Math.min(100, percent)));
    }

    /** 滑条两端各 1 像素是边框。 */
    private void dragVolume(double mx) {
        setVolume((mx - toggleX() - 1) / (TOGGLE_W - 2) * 100);
    }

    private void drawVolume(UiCanvas c, int mx, int my) {
        int x = toggleX();
        boolean hot = drag == Drag.VOLUME || overVolume(mx, my);
        c.fill(x, VOLUME_Y, x + TOGGLE_W, VOLUME_Y + VOLUME_H, hot ? KeyboardTheme.WIDGET_BORDER_HOVER : KeyboardTheme.WIDGET_BORDER);
        c.fill(x + 1, VOLUME_Y + 1, x + TOGGLE_W - 1, VOLUME_Y + VOLUME_H - 1, KeyboardTheme.VOLUME_BG);
        int end = x + 1 + (TOGGLE_W - 2) * volume / 100;
        c.fill(x + 1, VOLUME_Y + 1, end, VOLUME_Y + VOLUME_H - 1, KeyboardTheme.VOLUME_FILL);
        String text = c.translate("fifteen_key_ensemble.volume").replace("{0}", Integer.toString(volume));
        c.text(text, x + (TOGGLE_W - c.textWidth(text)) / 2 + 1, VOLUME_Y + 2, KeyboardTheme.WIDGET_TEXT);
    }

    /** 特效以按钮中心为原点。 */
    private final KeyEffects.Place center = new KeyEffects.Place() {
        @Override
        public double x(int key) {
            return noteX(key) + button / 2.0;
        }

        @Override
        public double y(int key) {
            return noteY(key) + button / 2.0;
        }
    };

    /** 每帧：更新跟弹进度和特效。 */
    private void follow(long now, double dt) {
        session.updateByNote(now, followSources(), host == null ? -1 : host.instrument(), this::judged);
        FollowSession.Result done = session.takeResult();
        if (done != null) {
            celebrate(done);
            if (host != null) {
                host.followResult(done);
            }
        }
        FollowTrack t = session.track();
        // 秒换成 tick 会差一点点尾数：停在转调后第一个音上等的时候，也要算已经到了
        home = t == null ? null : homeAt(t.tickAt(session.position()) + 1e-6);
        if (session.takePartChange()) { // 换了声部：把十五键移到谱子的调、最合适的八度
            goHome();
        }
        if (tracking && home != null && home.position() != pos) {
            moveWithScore(home.position());
        }
        bar.setHome(home == null ? null : KEY_NAMES[Math.floorMod(home.position() + MIDI_OFFSET, 12)]
                + (midiOct(home.position()) - 1), home != null && home.position() == pos);
        // 只有在放的时候才有提示；停下时很快淡出，已经回到开头就直接没有
        if (session.isPlaying()) {
            hints = Math.min(1, hints + dt / HINT_FADE);
        } else {
            hints = session.position() <= 0 ? 0 : Math.max(0, hints - dt / HINT_FADE);
        }
        effects.tick(dt);
        for (int i = 0; i < NOTE_COUNT; i++) {
            effects.press(i, notePressed[i], dt);
            int slot = i;
            double sounding = session.soundingFor(n -> slotIn(n) == slot);
            if (sounding >= 0) {
                effects.sounding(i, sounding);
            }
            if (notePressed[i] && session.sustaining(notePlaying[i])) {
                effects.sustain(i, dt);
            }
        }
        neighbors.update(dt, session, host == null ? List.of() : host.playedByOthers(), this::slotOf);
    }

    /**
     * 一遍弹完、成绩够了：所有按钮一起亮，同时响一声音效。分三档，和给几级“幸运”是同一套门槛（中八成、九成五、全中；
     * 练习模式、调慢的音乐盒、不到三十个音的都不算，决策 #71）。音效移到谱子的调上，光和音效一样长。
     */
    void celebrate(FollowSession.Result done) {
        int tier = FollowRewards.luckLevel(done);
        if (tier == 0) {
            return;
        }
        float pitch = FollowRewards.finalePitch(home == null ? 0 : home.tonic());
        effects.finale(tier, pitch);
        if (host != null) {
            host.finaleSound(tier, pitch);
        }
    }

    /**
     * 谱子放到 tick 时 15 个键该在哪。“超出音域”开着时可以伸到乐器音域外面（只数乐器发得出的音，决策 #70）：
     * 最合适的那个八度只差一两个键放不下时，不再整个掉下去一个八度；关着时只在音域里面。
     */
    private FollowTrack.Home homeAt(double tick) {
        return session.track().home(session.part(), tick, NOTE_OFFSETS, bottomPos(), topPos(), lowNote, highNote);
    }

    /** 把 15 个键移到谱子现在的调、最合适的八度；没有谱子时什么都不做。 */
    private void goHome() {
        if (home != null) {
            setPos(home.position());
        }
    }

    /** 按键编号 key 现在是第几个按钮，-1 = 不在十五个键上，或者这件乐器发不出。 */
    private int slotOf(int key) {
        if (!playable(key)) {
            return -1;
        }
        return slotFrom(pos, key);
    }

    /** 第一个键在 first 时，按键编号 key 是第几个按钮，-1 = 没有。 */
    private static int slotFrom(int first, int key) {
        return Math.max(-1, Arrays.binarySearch(NOTE_OFFSETS, key - first));
    }

    /** 谱子里的一个音归第几个按钮，-1 = 没有。跟随转调时按这个音自己那一段的位置算，不管现在移过去了没有。 */
    private int slotIn(FollowTrack.Note n) {
        return slotFrom(tracking ? homeAt(n.startTick()).position() : pos, n.key());
    }

    /** 同上，给提示用：“超出音域”关着时，乐器发不出的音没有提示。 */
    int slotOf(FollowTrack.Note n) {
        return beyond || playable(n.key()) ? slotIn(n) : -1;
    }

    /** 谱子里的这个音玩家弹得出来，要判定。 */
    private boolean judged(FollowTrack.Note n) {
        return playable(n.key()) && slotIn(n) >= 0;
    }

    /** 数字在上、键位字母在下，都画在按钮里面（两行文字共 17 像素高）。 */
    private void drawLabels(UiCanvas c, int i) {
        int x = noteX(i);
        int y = noteY(i);
        boolean playable = playable(pos + NOTE_OFFSETS[i]);
        String label = DEGREE_NAMES[i % 7];
        String key = NOTE_KEY_NAMES[i];
        int top = y + (button - 17) / 2;
        c.text(label, x + (button - c.textWidth(label)) / 2 + 1, top, playable ? KeyboardTheme.COLOR_NOTE_LABEL : KeyboardTheme.COLOR_DISABLED);
        c.text(key, x + (button - c.textWidth(key)) / 2 + 1, top + 9, playable ? KeyboardTheme.COLOR_KEY_HINT : KeyboardTheme.COLOR_DISABLED);
    }

    private void renderDial(KeyboardCanvas c, long now) {
        c.texture(KeyboardTheme.DIAL_FACE, dialX, dialY, dial, dial, 1f);
        motion.tick(now, pos);
        drawLimit(c, true, topPos());
        drawLimit(c, false, bottomPos());
        if (home != null) {
            drawScoreKey(c, home.tonic());
        }
        c.textureRotated(KeyboardTheme.DIAL_NEEDLE, dialX, dialY, dial, dial, dialDegrees(motion.at()), 1f);
        String name = KEY_NAMES[key()];
        c.text(name, (int) Math.round(dialCx() - c.textWidth(name) / 2.0), (int) Math.round(dialCy() - 4),
                KeyboardTheme.COLOR_DIAL_TEXT);
        if (pianoLabels) { // 和琴键条下面的八度标记同一行
            String key = "1 = " + name;
            c.text(key, (int) Math.round(dialCx() - c.textWidth(key) / 2.0), dialY + dial + 3, KeyboardTheme.COLOR_TITLE);
        }
        String hint = c.translate("fifteen_key_ensemble.hint_keys");
        boolean hinted = c.textWidth(hint) <= left - MARGIN - dialX; // 不碰到按钮才写
        if (hinted) {
            c.text(hint, dialX, dialY - HINT_RISE, KeyboardTheme.COLOR_HINT);
        }
        placeBeyond(c, hinted);
    }

    /** “超出音域”按钮放在表盘（和它上方那行说明）上面；左边太窄写不下字时，缩成表盘左上角外面的小图标。 */
    private void placeBeyond(UiCanvas c, boolean hinted) {
        beyondX = dialX;
        beyondW = Math.max(c.textWidth(c.translate("fifteen_key_ensemble.beyond.on")),
                c.textWidth(c.translate("fifteen_key_ensemble.beyond.off"))) + 10;
        beyondH = TOGGLE_H;
        beyondY = dialY - (hinted ? HINT_RISE + 3 : 5) - beyondH;
        int right = beyondY + beyondH <= fallTop ? left - 4 : Math.min(left - 4, piano.left() - 4); // 不盖住按钮和瀑布流
        if (beyondX + beyondW > right) {
            beyondX = dialX - 4;
            beyondY = dialY - 2;
            beyondW = beyondH = BEYOND_ICON;
        }
    }

    private void drawBeyond(KeyboardCanvas c, int mx, int my) {
        boolean icon = beyondW == BEYOND_ICON;
        drawSwitch(c, beyondX, beyondY, beyondW, beyondH, icon ? ""
                : c.translate(beyond ? "fifteen_key_ensemble.beyond.on" : "fifteen_key_ensemble.beyond.off"), beyond, mx, my);
        if (icon) { // 向两边伸出去的箭头
            int color = beyond ? KeyboardTheme.COLOR_PIANO_SPAN : KeyboardTheme.COLOR_HINT;
            double x = beyondX + beyondW / 2.0;
            double y = beyondY + beyondH / 2.0;
            mesh.rect(x - 1.5, y - 0.5, x + 1.5, y + 0.5, color, color);
            mesh.tri(x - 1.5, y - 2.5, color, x - 1.5, y + 2.5, color, x - 4, y, color);
            mesh.tri(x + 1.5, y - 2.5, color, x + 1.5, y + 2.5, color, x + 4, y, color);
            mesh.flush(c, false);
        }
    }

    private boolean overBeyond(double mx, double my) {
        return inside(mx, my, beyondX, beyondY, beyondW, beyondH);
    }

    /** 谱子的调：表盘外圈上的一颗珠子，在 1 对应的那个刻度上。 */
    private void drawScoreKey(KeyboardCanvas c, int tonic) {
        double a = Math.toRadians(tonic * 30);
        double r = dial * 0.48; // 外圈的半径
        double x = dialCx() + Math.sin(a) * r;
        double y = dialCy() - Math.cos(a) * r;
        double size = Math.max(2.5, dial * 0.043);
        mesh.roundRect(x, y, size + 1, size + 1, BEAD, 0xFF101820);
        mesh.roundRect(x, y, size, size, BEAD, KeyboardTheme.COLOR_SCORE_KEY);
        mesh.flush(c, false);
    }

    /** 圆角半径 = 半边长的圆角方块就是圆。 */
    static final double[] BEAD = Mesh.rimAngles(1, 1);

    /** 边界：越接近越清楚；撞上时再叠一层，亮一下。 */
    private void drawLimit(KeyboardCanvas c, boolean upper, int lastPos) {
        float alpha = motion.limitAlpha(upper);
        if (alpha > 0.01f) {
            c.textureRotated(KeyboardTheme.dialLimit(upper), dialX, dialY, dial, dial, dialDegrees(lastPos), alpha);
        }
        float flash = motion.bump.flash(upper ? 1 : -1);
        if (flash > 0.01f) {
            c.textureRotated(KeyboardTheme.dialLimit(upper), dialX, dialY, dial, dial, dialDegrees(lastPos), flash);
        }
    }

    /** 位置（按键编号，可以是小数）在表盘上的角度：C = 0°，顺时针。 */
    private static float dialDegrees(double p) {
        double steps = p + MIDI_OFFSET;
        return (float) ((steps - Math.floor(steps / 12) * 12) * 30);
    }

    /** 鼠标停在控件上时显示的说明，Screen 可以用它画原版样式的提示框；不需要时返回 null。 */
    public String hoverTooltip(UiCanvas c, int mouseX, int mouseY) {
        if (inside(mouseX, mouseY, toggleX(), MARGIN, TOGGLE_W, TOGGLE_H)) {
            return c.translate("fifteen_key_ensemble.toggle_normal.tooltip");
        }
        if (overVolume(mouseX, mouseY) && drag == Drag.NONE) {
            return c.translate("fifteen_key_ensemble.volume.tooltip");
        }
        String key = bar.tooltipKey(mouseX, mouseY);
        if (key == null && overBeyond(mouseX, mouseY) && drag == Drag.NONE) {
            key = "fifteen_key_ensemble.beyond.tooltip";
        }
        return key != null ? c.translate(key) : panel.tooltip(c, mouseX, mouseY);
    }

    /** 开关：和别的小按钮一样，开着时边框和字是黄的。 */
    static void drawSwitch(UiCanvas c, int x, int y, int w, int h, String label, boolean on, int mx, int my) {
        drawWidget(c, x, y, w, h, "", mx, my);
        int color = on ? KeyboardTheme.COLOR_PIANO_SPAN : KeyboardTheme.COLOR_HINT;
        if (on) {
            c.fill(x, y, x + w, y + 1, color);
            c.fill(x, y + h - 1, x + w, y + h, color);
            c.fill(x, y + 1, x + 1, y + h - 1, color);
            c.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
        }
        c.text(label, x + (w - c.textWidth(label)) / 2 + 1, y + (h - 8) / 2 + 1, color);
    }

    static void drawWidget(UiCanvas c, int x, int y, int w, int h, String label, int mx, int my) {
        boolean hover = inside(mx, my, x, y, w, h);
        c.fill(x, y, x + w, y + h, hover ? KeyboardTheme.WIDGET_BORDER_HOVER : KeyboardTheme.WIDGET_BORDER);
        c.fill(x + 1, y + 1, x + w - 1, y + h - 1, hover ? KeyboardTheme.WIDGET_BG_HOVER : KeyboardTheme.WIDGET_BG);
        c.text(label, x + (w - c.textWidth(label)) / 2 + 1, y + (h - 8) / 2 + 1, KeyboardTheme.WIDGET_TEXT);
    }

    // =========================================================== 能跟的谱子

    /** 由各版本的 Screen 提供：玩家身上的乐谱列表、原 mod 的类加载器。 */
    public void setSheetSource(Supplier<List<SheetRef>> source, ClassLoader loader) {
        this.sheetSource = source;
        this.sheetLoader = loader;
    }

    /** 由各版本的 Screen 提供：附近在放的音乐盒、副手的总谱。 */
    public void setFollowHost(FollowHost host) {
        this.host = host;
    }

    private List<FollowSession.Source> followSources() {
        List<FollowSession.Source> out = new ArrayList<>();
        for (FollowHost.Box box : host == null ? List.<FollowHost.Box>of() : host.boxes()) {
            out.add(new FollowSession.Source(FollowSession.Kind.BOX, box.key(), box.title(), false, box::score, false,
                    box.seconds(), box.loopSeconds(), box.slowed()));
        }
        FollowHost.Hand hand = host == null ? null : host.hand();
        if (hand != null) {
            out.add(new FollowSession.Source(FollowSession.Kind.HAND, hand.key(), hand.title(), true, hand::score, hand.failed(), 0, 0));
        }
        for (SheetRef r : sheetSource.get()) {
            out.add(new FollowSession.Source(FollowSession.Kind.SHEET, "sheet:" + r.id() + "/" + r.version(),
                    r.title().isEmpty() ? "?" : r.title(), r.offhand(), () -> sheetScore(r), XercaSheets.failed(r), 0, 0));
        }
        return out;
    }

    /** Music Maker 的乐谱换算成总谱（一个声部）；还没读到时 null。 */
    private Score sheetScore(SheetRef r) {
        SheetData data = sheetLoader == null ? null : XercaSheets.get(r, sheetLoader);
        return data == null ? null
                : LegacyConverter.convert(List.of(new LegacyConverter.LegacySheet(data, -1, r.title()))).score();
    }

    /** 文字宽度超过 maxW 时从末尾截短，加 ".." 表示省略。 */
    static String fit(UiCanvas c, String text, int maxW) {
        if (c.textWidth(text) <= maxW) {
            return text;
        }
        String t = text;
        while (t.length() > 1 && c.textWidth(t + "..") > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "..";
    }

    // =========================================================== 输入

    public Action mouseClicked(double mx, double my) {
        if (bar.click(mx, my)) {
            return Action.HANDLED;
        }
        if (inside(mx, my, toggleX(), MARGIN, TOGGLE_W, TOGGLE_H)) {
            return Action.SWITCH_TO_NORMAL;
        }
        if (overVolume(mx, my)) {
            drag = Drag.VOLUME;
            dragVolume(mx);
            return Action.HANDLED;
        }
        if (overBeyond(mx, my)) {
            toggleBeyond();
            return Action.HANDLED;
        }
        if (panel.click(mx, my)) {
            return Action.HANDLED;
        }
        if (piano.contains(mx, my)) {
            drag = Drag.PIANO;
            grabPiano(mx);
            return Action.HANDLED;
        }
        if (onDial(mx, my)) {
            drag = Drag.DIAL;
            pressDial(mx, my);
            return Action.HANDLED;
        }
        int id = buttonAt(mx, my);
        if (id < 0) {
            return Action.NONE;
        }
        drag = Drag.BUTTON;
        moveMouseTo(id);
        return Action.HANDLED;
    }

    public void mouseReleased() {
        moveMouseTo(-1);
        drag = Drag.NONE;
        bar.release();
        motion.bump.push(0); // 松手后弹回最后一个能到的位置
        piano.bump.push(0);
    }

    /** 鼠标按住的按钮换成 id（-1 = 松开）。 */
    private void moveMouseTo(int id) {
        int old = mouseHeld;
        mouseHeld = id;
        sync(old);
        sync(id);
    }

    /** 第 i 个键该不该响：键盘按着或鼠标按着就响，两边都松开才停（互不掐断）。 */
    private void sync(int i) {
        if (i < 0) {
            return;
        }
        if (keyDown[i] || mouseHeld == i) {
            pressNote(i); // 已经在响时不会重复触发（键盘连发也走这里）
        } else {
            releaseNote(i);
        }
    }

    /** 拖钢琴键条、转表盘；按住按钮滑过其他按钮时依次弹奏。 */
    public void mouseDragged(double mx, double my) {
        if (bar.isDragging()) {
            bar.drag(mx);
            return;
        }
        switch (drag) {
            case PIANO -> dragPiano(mx);
            case DIAL -> turnDialTo(mx, my);
            case VOLUME -> dragVolume(mx);
            case BUTTON -> {
                int id = buttonAt(mx, my);
                if (id >= 0 && id != mouseHeld) {
                    moveMouseTo(id);
                }
            }
            default -> {
            }
        }
    }

    /** 滚轮：展开的菜单、右边的名单里翻动；在音量滑条上调音量。@return 是否处理了 */
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (bar.scroll(delta) || panel.scroll(mx, my, delta)) {
            return true;
        }
        if (!overVolume(mx, my)) {
            return false;
        }
        setVolume(volume + Math.signum(delta) * VOLUME_STEP);
        return true;
    }

    /** @return 是否处理了这个键 */
    /** @param modifiers 此刻按着的修饰键（GLFW 修饰键位，Shift = 1） */
    public boolean keyPressed(int key, int modifiers) {
        for (int i = 0; i < NOTE_KEYS.length; i++) {
            if (NOTE_KEYS[i] == key) {
                keyDown[i] = true;
                sync(i);
                return true;
            }
        }
        if (key == KEY_SPACE && session.ownClock()) {
            session.togglePlay();
            return true;
        }
        if (key == KEY_R && session.ownClock()) {
            session.restart();
            return true;
        }
        if (key == KEY_T && session.ownClock()) {
            session.setPractice(!session.practice());
            return true;
        }
        if ((key == KEY_Z || key == KEY_X) && session.track() != null) {
            session.choosePart(stepPart(session.part(), session.track().partCount(), key == KEY_X ? 1 : -1));
            return true;
        }
        if (key == KEY_F && (modifiers & MOD_SHIFT) != 0) {
            stopTracking();
            setPos(fitPos(DEFAULT_POS));
            return true;
        }
        if (key == KEY_F && home != null) {
            goHome();
            return true;
        }
        if (key == KEY_A || key == KEY_LEFT_BRACKET) {
            changeOctave(-1);
            return true;
        }
        if (key == KEY_D || key == KEY_RIGHT_BRACKET) {
            changeOctave(1);
            return true;
        }
        if (key == KEY_W || key == KEY_S) {
            changeKey(key == KEY_W ? 1 : -1);
            return true;
        }
        return false;
    }

    /** 声部列表里往后（delta = 1）或往前（−1）一项：−1（只听）、0 … count − 1，到头绕回去。 */
    static int stepPart(int part, int count, int delta) {
        return Math.floorMod(part + 1 + delta, count + 1) - 1;
    }

    public boolean keyReleased(int key) {
        for (int i = 0; i < NOTE_KEYS.length; i++) {
            if (NOTE_KEYS[i] == key) {
                keyDown[i] = false;
                sync(i);
                return true;
            }
        }
        return false;
    }

    // =========================================================== 音域

    /** pos 的下限：乐器最低的键。“超出音域”开着时，可以低到只剩最高的键还在音域内，但不移出琴键条。 */
    private int bottomPos() {
        return beyond ? Math.max(0, lowNote - NOTE_OFFSETS[NOTE_COUNT - 1]) : lowNote;
    }

    /** pos 的上限：15 个键全部落在乐器音域内。“超出音域”开着时，可以高到只剩第一个键还在音域内，但不移出琴键条。 */
    private int topPos() {
        return beyond ? Math.max(maxPos, Math.min(highNote, TOTAL_NOTES - 1 - NOTE_OFFSETS[NOTE_COUNT - 1])) : maxPos;
    }

    private int clampPos(int p) {
        return Math.max(bottomPos(), Math.min(topPos(), p));
    }

    /** 点“超出音域”按钮。 */
    boolean toggleBeyond() {
        beyond = !beyond;
        motion.setLimits(bottomPos(), topPos());
        if (!beyond) {
            setPos(fitPos(pos));
        }
        return true;
    }

    /** 点“跟随转调”按钮；没有谱子时没有这个按钮，什么都不做。 */
    boolean toggleTracking() {
        if (home == null) {
            return false;
        }
        tracking = !tracking;
        if (tracking) {
            goHome();
        }
        return true;
    }

    /**
     * 把 p 放进这件乐器的可用范围：先保持调不变、按整八度移动（比如默认的 C4 在音域窄的乐器上
     * 变成 C3，而不是被截成别的调），实在放不下才贴到边界。
     */
    private int fitPos(int p) {
        return fitPos(p, lowNote, maxPos);
    }

    private static int fitPos(int p, int low, int high) {
        while (p > high && p - 12 >= low) {
            p -= 12;
        }
        while (p < low && p + 12 <= high) {
            p += 12;
        }
        return Math.max(low, Math.min(high, p));
    }

    private boolean playable(int note) {
        return note >= lowNote && note <= highNote;
    }

    /** 当前调：0 = C … 11 = B。 */
    private int key() {
        return Math.floorMod(pos + MIDI_OFFSET, 12);
    }

    private void setPos(int p) {
        int next = clampPos(p);
        if (next != pos) {
            releaseAll();
            place(next);
        }
    }

    private void place(int next) {
        if (Math.abs(next - pos) > 6) { // 跨八度：表盘指针不多转整圈
            motion.shift((int) Math.round((next - pos) / 12.0) * 12);
        }
        pos = next;
        rememberedPos = next;
    }

    /** 玩家自己挪位置：真的动了，就不再跟随转调。 */
    private void moveByHand(int p) {
        int before = pos;
        setPos(p);
        if (pos != before) {
            stopTracking();
        }
    }

    /**
     * 玩家自己定了位置，不再跟着谱子走。没有谱子时这个开关不起作用、界面上也没有它的按钮，不去动它：
     * 不然自由弹奏时挪一下位置，就把默认开着的跟随悄悄关掉了。
     */
    private void stopTracking() {
        if (home != null) {
            tracking = false;
        }
    }

    /**
     * 谱子转调了，自动移过去。按着的键照样断开，只有一种例外：稍微早按、已经弹对的新一段里的音接着响，
     * 不然转调后的第一个音总会被掐掉。
     */
    private void moveWithScore(int next) {
        for (int i = 0; i < NOTE_COUNT; i++) {
            FollowTrack.Note n = notePressed[i] ? session.heldNote(notePlaying[i]) : null;
            if (notePressed[i] && (n == null || homeAt(n.startTick()).position() != next)) {
                releaseNote(i);
                cut[i] = true;
            }
        }
        place(next);
    }

    /** 第一个键的按键编号。 */
    int position() {
        return pos;
    }

    boolean isBeyond() {
        return beyond;
    }

    /** 曲终的特效现在放的是哪一档；0 = 没有。 */
    int finaleTier() {
        return effects.finaleTier();
    }

    boolean isTracking() {
        return tracking;
    }

    public int octave() {
        return midiOct(pos) - 1;
    }

    /** 调升（delta = 1）或降（−1）一个半音，和把表盘拧一格一样；到头了就顶一下。 */
    private void changeKey(int delta) {
        int target = pos + delta;
        if (target == clampPos(target)) {
            moveByHand(target);
        } else {
            motion.bump.hit(delta);
            piano.bump.hit(delta);
        }
    }

    public void changeOctave(int delta) {
        int oct = midiOct(pos) + delta;
        if (octaveAllowed(oct)) {
            moveByHand(toPos(oct, key()));
        } else {
            piano.bump.hit(Integer.signum(delta));
        }
    }

    // =========================================================== 发声

    private void hold(int noteId) {
        if (!playable(noteId)) {
            return;
        }
        if (holds[noteId]++ == 0) {
            sound.play(noteId, volume / 100f);
        }
    }

    private void unhold(int noteId) {
        if (!playable(noteId) || holds[noteId] == 0) {
            return;
        }
        if (--holds[noteId] == 0) {
            sound.stop(noteId);
        }
    }

    private void pressNote(int i) {
        if (i < 0 || notePressed[i] || cut[i]) {
            return; // 按键连发
        }
        notePressed[i] = true;
        // 弹对了谱子里的音，就响那个音自己的音高：转调前后早按、晚按一点时，它和这个键现在的音高不一样
        FollowTrack.Note hit = session.press(n -> judged(n) && slotIn(n) == i);
        notePlaying[i] = hit != null ? hit.key() : pos + NOTE_OFFSETS[i];
        hold(notePlaying[i]);
        effects.ripple(i);
        if (hit != null) {
            effects.burst(i);
        }
    }

    private void releaseNote(int i) {
        if (i < 0) {
            return;
        }
        cut[i] = false;
        if (!notePressed[i]) {
            return;
        }
        notePressed[i] = false;
        unhold(notePlaying[i]);
        session.release(notePlaying[i]);
        notePlaying[i] = -1;
    }

    /** 松开所有按键并停止所有声音（换音域、切换模式、关闭界面时调用）。 */
    public void releaseAll() {
        Arrays.fill(keyDown, false);
        for (int i = 0; i < NOTE_COUNT; i++) {
            releaseNote(i);
        }
        mouseHeld = -1;
        for (int n = 0; n < TOTAL_NOTES; n++) {
            if (holds[n] > 0) {
                holds[n] = 0;
                sound.stop(n);
            }
        }
    }

    public void close() {
        releaseAll();
        session.close();
    }
}
