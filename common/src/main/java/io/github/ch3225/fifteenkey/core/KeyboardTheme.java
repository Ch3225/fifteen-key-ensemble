package io.github.ch3225.fifteenkey.core;

/**
 * 所有视觉相关的路径和参数集中在这里，重做视觉时只改这个文件和贴图。
 * 简约风格贴图由 tools/gen_ui.py 用几何图形生成（textures/gui/simple/）。
 */
public final class KeyboardTheme {
    private KeyboardTheme() {
    }

    public static final String MOD_ID = "fifteen_key_ensemble";

    private static final String SIMPLE = "textures/gui/simple/";

    // ---- 音符按钮：7 种颜色对应 1~7 ----
    public static final String[] NOTE_COLORS = {"red", "orange", "yellow", "green", "cyan", "blue", "purple"};

    public static String chordButton(boolean pressed) {
        return SIMPLE + (pressed ? "chord_pressed.png" : "chord.png");
    }

    /** 七种颜色的数值，与 tools/gen_ui.py 的 NOTE_COLORS 相同。 */
    public static final int[] NOTE_ARGB = {
            0xFFFF6B6B, 0xFFFFA94D, 0xFFFFE066, 0xFF69DB7C, 0xFF66D9E8, 0xFF748FFC, 0xFFB197FC};

    // ---- 钢琴键条 ----
    /** 标在琴键上的圆球，颜色与 1~7 的按钮相同；pressed = 白边。 */
    public static String noteBall(int degree, boolean pressed) {
        return SIMPLE + "ball_" + NOTE_COLORS[degree] + (pressed ? "_pressed.png" : ".png");
    }

    public static final int PIANO_BED = 0xFF18181E;
    /** 框住 15 个键范围的框。 */
    public static final int COLOR_PIANO_SPAN = 0xFFFFD43B;
    /** 谱子建议的位置：一个很淡的灰框（淡到什么程度就写在这个颜色的透明度里）。 */
    public static final int COLOR_PIANO_GHOST = 0x73C8C8D2;
    /** 建议位置里的白键：比范围外的亮一点，没有范围里的那么亮。 */
    public static final int PIANO_GHOST_WHITE = 0xFFC6C6CE;
    public static final int COLOR_PIANO_LABEL = 0xAAFFFFFF;
    /** 到头时的红色，与表盘边界相同（tools/gen_ui.py 的 LIMIT）。 */
    public static final int COLOR_LIMIT = 0xFFFF5C78;

    public static int withAlpha(int argb, float alpha) {
        return Math.round(255 * Math.max(0, Math.min(1, alpha))) << 24 | argb & 0xFFFFFF;
    }

    /** 两种颜色按 t（0..1）混合，不含透明度。 */
    public static int mix(int a, int b, double t) {
        int out = 0;
        for (int sh = 16; sh >= 0; sh -= 8) {
            out = out << 8 | (int) Math.round((a >> sh & 255) + ((b >> sh & 255) - (a >> sh & 255)) * t);
        }
        return out;
    }

    /** 琴键底色：15 个键范围内的最亮，范围外的暗一些，乐器发不出的音最暗。 */
    public static int pianoKey(boolean black, boolean playable, boolean inSpan) {
        if (!playable) {
            return black ? 0xFF18181E : 0xFF3C3C44;
        }
        if (inSpan) {
            return black ? 0xFF26262E : 0xFFFFFFFF;
        }
        return black ? 0xFF26262E : 0xFFA4A4AE;
    }

    // ---- 调式表盘 ----
    /** 表盘底，含 12 个刻度。 */
    public static final String DIAL_FACE = SIMPLE + "dial_face.png";

    /** 指针，画的是指向正上方的样子，用时旋转。 */
    public static final String DIAL_NEEDLE = SIMPLE + "dial_needle.png";

    /**
     * 表盘上的边界：一条挡线，过不去的那一侧外圈变红、内侧有一片渐隐的光。
     * 画的是"最后一个能转到的刻度在正上方"的样子，用时旋转；upper = 上限（挡在顺时针一侧），否则下限。
     */
    public static String dialLimit(boolean upper) {
        return SIMPLE + (upper ? "dial_limit_high.png" : "dial_limit_low.png");
    }

    // ---- 背景 ----
    /** 背景帧数；0 = 不画贴图背景。 */
    public static final int BACKGROUND_FRAMES = 0;
    public static final int BACKGROUND_FRAME_MS = 100;
    public static final int BACKGROUND_WIDTH = 520;
    public static final int BACKGROUND_HEIGHT = 260;
    /** 没有背景贴图时的底色（ARGB）；alpha 为 0 表示完全透明，不画任何底色。 */
    public static final int BACKDROP_COLOR = 0x00000000;

    public static String backgroundFrame(int index) {
        return "textures/gui/background/" + index + ".png";
    }

    // ---- 粒子（暂时停用，之后改为程序动态生成）----
    public static final boolean PARTICLES_ENABLED = false;
    /** 普通粒子贴图 1..18，特殊粒子 19..26。 */
    public static final int PARTICLE_NORMAL_MAX = 18;
    public static final int PARTICLE_SPECIAL_MIN = 19;
    public static final int PARTICLE_SPECIAL_MAX = 26;

    public static String particle(int id) {
        return "textures/gui/particle/" + id + ".png";
    }

    // ---- 文字颜色 ----
    public static final int COLOR_NOTE_LABEL = 0xFFFFFFFF;
    public static final int COLOR_CHORD_LABEL = 0xFFFFFFFF;
    public static final int COLOR_KEY_HINT = 0xCCFFE066;
    public static final int COLOR_TITLE = 0xFFFFFFFF;
    /** 说明、时间这类次要文字。 */
    public static final int COLOR_HINT = 0xCCFFFFFF;
    public static final int COLOR_SEPARATOR = 0x66FFFFFF;
    public static final int COLOR_DIAL_TEXT = 0xFFFFD43B;
    /** 谱子的调：表盘外圈上的珠子、“定位”按钮的字。 */
    public static final int COLOR_SCORE_KEY = 0xFF4DE8B4;
    /** 右边“周围的演奏”名单的底色。 */
    public static final int NEIGHBOR_BG = 0x77101820;
    /** 音量滑条：底色、已经到的那一段。 */
    public static final int VOLUME_BG = 0x99101820;
    public static final int VOLUME_FILL = 0x884D8FC4;
    public static final int COLOR_DISABLED = 0x66FFFFFF;

    // ---- 自绘小按钮（切换模式）----
    public static final int WIDGET_BG = 0x66000000;
    public static final int WIDGET_BG_HOVER = 0x99000000;
    public static final int WIDGET_BORDER = 0x99FFFFFF;
    public static final int WIDGET_BORDER_HOVER = 0xFFFFFFFF;
    public static final int WIDGET_TEXT = 0xFFFFFFFF;
}
