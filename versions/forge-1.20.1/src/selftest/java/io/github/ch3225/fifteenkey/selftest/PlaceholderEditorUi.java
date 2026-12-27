package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.editor.EditorHost;
import io.github.ch3225.fifteenkey.core.editor.EditorUi;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;

import java.util.IllegalFormatException;
import java.util.List;
import java.util.Locale;

/**
 * 画布测试图（原来的占位编辑器界面；正式界面换成 ScoreEditorUi 后移到自检源码集，不进发布 jar，
 * 用自检脚本命令 {@code open canvastest} 打开）。只依赖 {@link ScoreCanvas} 和 {@link EditorHost}，不碰 Minecraft 类。
 *
 * <p>画一张浅色“谱纸”，上面是一张<b>画布测试图</b>，用来在游戏里肉眼检查
 * {@link io.github.ch3225.fifteenkey.editor.client.GuiScoreCanvas} 的每种绘图：
 * 五线谱（rect）、高音谱号与 4/4 拍号、带符干的音符、加线和升号、附点、两组斜符杠（quad，两种顶点绕向）、休止符、
 * 符尾、半透明和着色的音符（glyph 的 alpha 与颜色）、各种小字号与亚像素间距、缩放文字、嵌套裁剪。各部分上方有小字标注。
 * 下面是总谱标题、声部列表，以及两个文字按钮：“试奏音阶”（用第 1 个声部的乐器弹 C 大调音阶，在 tick 里排时间）、
 * “保存”（{@code host.save(score)}，显示保存结果）。测试图的标注是写死的中文，只给开发时看（这里故意保留小于 1 的文字缩放，用来对比）。</p>
 */
public final class PlaceholderEditorUi implements EditorUi {
    private static final int SCALE_STEP_TICKS = 5;
    private static final int[] SCALE = {60, 62, 64, 65, 67, 69, 71, 72};
    private static final int SCALE_VELOCITY = 100;

    private static final int PAPER = 0xFFF7F3E8;
    private static final int INK = 0xFF1A1A1A;
    private static final int LABEL = 0xFF9C4A00;
    private static final int FRAME = 0xFF8A8A8A;
    private static final int GHOST = 0x601A1A1A;
    private static final int RED = 0xFFD03030;
    /** 饱和蓝与半透明蓝（字形边缘发暗时在这两种颜色上最明显）。 */
    private static final int BLUE = 0xFF1040FF, BLUE_HALF = 0x801040FF;
    private static final int BTN = 0xFF3B6EA8;
    private static final int BTN_HOVER = 0xFF5A8CCB;
    private static final int BTN_OFF = 0xFF9A9A9A;
    private static final int BTN_TEXT = 0xFFFFFFFF;
    private static final int OK = 0xFF2E7D32;
    private static final int ERR = 0xFFC62828;

    /** 谱线间距（GUI 像素）。 */
    private static final float S = 6f;
    /** 以下单位都是 staff space。 */
    private static final float STAFF_LINE = 0.13f, LEDGER = 0.16f, STEM = 0.12f, BEAM = 0.5f, STEM_LEN = 3.5f;
    private static final float LABEL_SCALE = 0.75f;
    private static final int BUTTON_H = 14;

    private final Score score;
    private final EditorHost host;
    /** 各声部的发声音符数（打开时算一次）。 */
    private final int[] noteCounts;

    private int width;
    private int height;
    /** 按钮位置（每帧排版时更新）；x &lt; 0 表示还没画过。 */
    private int playX = -1, saveX = -1, buttonY, playW, saveW;
    private boolean saving;
    private String messageKey;
    private boolean messageOk;
    /** 音阶播放进度：-1 = 没在播；否则为已经过的 tick 数。 */
    private int scaleTick = -1;
    private int scaleInstrument;

    public PlaceholderEditorUi(Score score, EditorHost host) {
        this.score = score;
        this.host = host;
        List<Part> parts = score.parts();
        noteCounts = new int[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            noteCounts[i] = ScoreTimeline.soundingNotes(parts.get(i), score.tempo()).size();
        }
    }

    // ======================= EditorUi =======================

    @Override
    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    @Override
    public void tick() {
        if (scaleTick < 0) {
            return;
        }
        if (scaleTick % SCALE_STEP_TICKS == 0) {
            int step = scaleTick / SCALE_STEP_TICKS;
            if (step > 0) {
                host.noteOff(scaleInstrument, SCALE[step - 1]);
            }
            if (step >= SCALE.length) {
                scaleTick = -1;
                return;
            }
            host.noteOn(scaleInstrument, SCALE[step], SCALE_VELOCITY);
        }
        scaleTick++;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) {
            return false;
        }
        if (playEnabled() && inside(x, y, playX, buttonY, playW)) {
            startScale();
            return true;
        }
        if (!saving && inside(x, y, saveX, buttonY, saveW)) {
            saving = true; // host.save 可能同步回调 onSaveResult（乐谱太大），所以先置位
            messageKey = null;
            host.save(score);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return false; // Esc 等交给外壳（关闭界面）
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        return false;
    }

    @Override
    public void onClose() {
        scaleTick = -1;
        host.allNotesOff(); // 占位界面不改乐谱，所以关闭时不用保存
    }

    @Override
    public void onSaveResult(boolean ok, int version, String messageKey) {
        saving = false;
        this.messageKey = messageKey;
        this.messageOk = ok;
    }

    private boolean playEnabled() {
        return !score.parts().isEmpty();
    }

    private void startScale() {
        host.allNotesOff();
        scaleInstrument = score.parts().isEmpty() ? 0 : score.parts().get(0).defaultInstrument();
        scaleTick = 0;
    }

    private static boolean inside(double x, double y, int bx, int by, int bw) {
        return bx >= 0 && x >= bx && x < bx + bw && y >= by && y < by + BUTTON_H;
    }

    // ======================= 绘制 =======================

    @Override
    public void render(ScoreCanvas c, int mouseX, int mouseY) {
        int px = 8, py = 8, pw = width - 16, ph = height - 16;
        if (pw <= 0 || ph <= 0) {
            return;
        }
        c.rect(px, py, pw, ph, PAPER);
        c.pushClip(px, py, pw, ph); // 整张纸是最外层裁剪（下面的裁剪测试因此是三层嵌套）

        String title = score.meta().title().isEmpty() ? c.translate("fifteen_key_ensemble.score.untitled") : score.meta().title();
        c.textScaled(title, px + 8, py + 6, 1.5f, INK);
        String hint = "占位界面 · 画布测试图";
        c.textScaled(hint, px + pw - 8 - c.textWidth(hint) * LABEL_SCALE, py + 8, LABEL_SCALE, LABEL);

        float staffTop = py + 50;
        drawStaffPicture(c, px + 14, staffTop);
        float row2 = staffTop + 4 * S + 30;
        drawSecondRow(c, px + 14, row2);
        float row3End = drawThirdRow(c, px + 14, row2 + 34 + 9);

        buttonY = py + ph - BUTTON_H - 6;
        int partsTop = (int) Math.ceil(row3End + 4);
        drawParts(c, px + 10, partsTop, pw - 20, buttonY - 4 - partsTop);
        drawButtons(c, px + 10, mouseX, mouseY);
        c.popClip();
    }

    /** 谱表第 steps 个半格处的 y（steps = 0 为最下线，每 +1 升半个谱线间距）。 */
    private static float yAt(float top, int steps) {
        return top + 4 * S - steps * S / 2f;
    }

    /** 小字标注；row 0 / 1 两行交错，免得相邻的标注重叠。 */
    private static void label(ScoreCanvas c, String text, float x, float top, int row) {
        c.textScaled(text, x - 2, top - 1.7f * S - 16 + row * 8, LABEL_SCALE, LABEL);
    }

    private static void stemUp(ScoreCanvas c, Glyph head, float nx, float ny, int argb) {
        stemUp(c, head, nx, ny, S, argb);
    }

    private static void stemDown(ScoreCanvas c, Glyph head, float nx, float ny, int argb) {
        stemDown(c, head, nx, ny, S, argb);
    }

    /** 上干，谱线间距 s。 */
    private static void stemUp(ScoreCanvas c, Glyph head, float nx, float ny, float s, int argb) {
        float right = nx + head.stemUpSEx() * s;
        float y0 = ny - head.stemUpSEy() * s;
        c.rect(right - STEM * s, y0 - STEM_LEN * s, STEM * s, STEM_LEN * s, argb);
    }

    /** 下干，谱线间距 s。 */
    private static void stemDown(ScoreCanvas c, Glyph head, float nx, float ny, float s, int argb) {
        float left = nx + head.stemDownNWx() * s;
        float y0 = ny - head.stemDownNWy() * s;
        c.rect(left, y0, STEM * s, STEM_LEN * s, argb);
    }

    /** 测试图第一行：一行五线谱（做法同 wip/glyphs/demo/Demo.java）。 */
    private static void drawStaffPicture(ScoreCanvas c, float x0, float top) {
        Glyph nb = Glyph.NOTEHEAD_BLACK;
        float cx = x0 + 0.8f * S;
        float tx = cx + (Glyph.G_CLEF.advance() + 1f) * S;
        // 先排好各项的横坐标，才能先画谱线、再把符号叠在上面
        float step = (nb.advance() + 2.5f) * S;
        float pair = 3.2f * S;
        float xHalf = tx + (Glyph.TIME_SIG_4.advance() + 2f) * S;
        float xSharp = xHalf + step;
        float xDot = xSharp + step;
        float xBeamA = xDot + (nb.advance() + 3.2f) * S;
        float xBeamB = xBeamA + pair + step;
        float xRest = xBeamB + pair + step;
        float xFlag = xRest + (Glyph.REST_QUARTER.advance() + 2.5f) * S;
        float xGhost = xFlag + step + S;
        float xRed = xGhost + step;
        float xBar = xRed + step;
        float barW = LEDGER * S;

        for (int i = 0; i < 5; i++) {
            c.rect(x0, top + i * S - STAFF_LINE * S / 2, xBar + barW - x0, STAFF_LINE * S, INK);
        }
        c.rect(xBar, top, barW, 4 * S, INK); // 小节线

        // 谱号、拍号
        c.glyph(Glyph.G_CLEF, cx, yAt(top, 2), S, INK);
        label(c, "谱号", cx, top, 0);
        c.glyph(Glyph.TIME_SIG_4, tx, top + S, S, INK);
        c.glyph(Glyph.TIME_SIG_4, tx, top + 3 * S, S, INK);
        label(c, "拍号", tx, top, 1);

        // 二分音符 G4，符干向上
        float y = yAt(top, 2);
        c.glyph(Glyph.NOTEHEAD_HALF, xHalf, y, S, INK);
        stemUp(c, Glyph.NOTEHEAD_HALF, xHalf, y, INK);
        label(c, "二分", xHalf, top, 0);

        // 四分音符 C4：下加一线 + 升号
        y = yAt(top, -2);
        c.rect(xSharp - 0.4f * S, y - LEDGER * S / 2, (nb.right() - nb.left() + 0.8f) * S, LEDGER * S, INK);
        c.glyph(Glyph.ACCIDENTAL_SHARP, xSharp - 0.25f * S - Glyph.ACCIDENTAL_SHARP.right() * S, y, S, INK);
        c.glyph(nb, xSharp, y, S, INK);
        stemUp(c, nb, xSharp, y, INK);
        label(c, "升号 加线", xSharp - 6, top, 1);

        // 附点四分音符 B4，符干向下
        y = yAt(top, 4);
        c.glyph(nb, xDot, y, S, INK);
        stemDown(c, nb, xDot, y, INK);
        c.glyph(Glyph.AUGMENTATION_DOT, xDot + (nb.advance() + 0.4f) * S, y - 0.5f * S, S, INK);
        label(c, "附点 下干", xDot, top, 0);

        // 斜符杠 1：G4 → B4，符干向上；quad 按“左上、右上、右下、左下”给出
        float ya = yAt(top, 2), xb = xBeamA + pair, yb = yAt(top, 4);
        c.glyph(nb, xBeamA, ya, S, INK);
        c.glyph(nb, xb, yb, S, INK);
        stemUp(c, nb, xBeamA, ya, INK);
        stemUp(c, nb, xb, yb, INK);
        float lx = xBeamA + (nb.stemUpSEx() - STEM) * S, rx = xb + nb.stemUpSEx() * S;
        float ta = ya - (nb.stemUpSEy() + STEM_LEN) * S, tb = yb - (nb.stemUpSEy() + STEM_LEN) * S;
        c.quad(lx, ta, rx, tb, rx, tb + BEAM * S, lx, ta + BEAM * S, INK);
        label(c, "斜梁", xBeamA, top, 1);

        // 斜符杠 2：D5 → A4，符干向下；quad 按另一种绕向“左上、左下、右下、右上”给出
        ya = yAt(top, 7);
        xb = xBeamB + pair;
        yb = yAt(top, 5);
        c.glyph(nb, xBeamB, ya, S, INK);
        c.glyph(nb, xb, yb, S, INK);
        stemDown(c, nb, xBeamB, ya, INK);
        stemDown(c, nb, xb, yb, INK);
        lx = xBeamB + nb.stemDownNWx() * S;
        rx = xb + (nb.stemDownNWx() + STEM) * S;
        float ba = ya - (nb.stemDownNWy() - STEM_LEN) * S, bb = yb - (nb.stemDownNWy() - STEM_LEN) * S;
        c.quad(lx, ba - BEAM * S, lx, ba, rx, bb, rx, bb - BEAM * S, INK);
        label(c, "斜梁 反绕向", xBeamB, top, 0);

        // 四分休止符（原点在中线）
        c.glyph(Glyph.REST_QUARTER, xRest, yAt(top, 4), S, INK);
        label(c, "休止", xRest, top, 1);

        // 带符尾的八分音符 A4：符尾锚点对准符干末端
        y = yAt(top, 3);
        c.glyph(nb, xFlag, y, S, INK);
        stemUp(c, nb, xFlag, y, INK);
        float stemLeft = xFlag + (nb.stemUpSEx() - STEM) * S;
        float stemTop = y - (nb.stemUpSEy() + STEM_LEN) * S;
        Glyph fl = Glyph.FLAG_8TH_UP;
        c.glyph(fl, stemLeft - fl.attachX() * S, stemTop + fl.attachY() * S, S, INK);
        label(c, "符尾", xFlag, top, 0);

        // 半透明（alpha 0x60）的 G4 与红色的 F5
        y = yAt(top, 2);
        c.glyph(nb, xGhost, y, S, GHOST);
        stemUp(c, nb, xGhost, y, GHOST);
        label(c, "半透明", xGhost, top, 1);
        y = yAt(top, 8);
        c.glyph(nb, xRed, y, S, RED);
        stemDown(c, nb, xRed, y, RED);
        label(c, "着色", xRed, top, 0);
    }

    /** 测试图第二行：小字号、亚像素间距、缩放文字、嵌套裁剪。y 为这一行的上沿。 */
    private static void drawSecondRow(ScoreCanvas c, float x0, float y) {
        float x = x0;
        // 小字号：带符干的四分音符字形，谱线间距 2 / 3 / 4 / 6
        c.textScaled("小字号 S=2,3,4,6", x, y - 9, LABEL_SCALE, LABEL);
        for (float s : new float[]{2f, 3f, 4f, 6f}) {
            c.glyph(Glyph.NOTE_QUARTER_UP, x, y + 26, s, INK);
            x += (Glyph.NOTE_QUARTER_UP.advance() + 0.8f) * s + 2;
        }
        x += 12;
        // 亚像素：8 个符头，间距 5.25（取整的话会出现 5、5、5、6 的不均匀间距）
        c.textScaled("间距 5.25", x, y - 9, LABEL_SCALE, LABEL);
        for (int i = 0; i < 8; i++) {
            c.glyph(Glyph.NOTEHEAD_BLACK, x + i * 5.25f, y + 14, 3f, INK);
        }
        x += 8 * 5.25f + 12;
        // 缩放文字 ×0.5 / ×1 / ×1.5
        c.textScaled("缩放文字", x, y - 9, LABEL_SCALE, LABEL);
        c.textScaled("Aa音", x, y + 4, 0.5f, INK);
        c.textScaled("Aa音", x + 12, y + 2, 1f, INK);
        c.textScaled("Aa音", x + 36, y, 1.5f, INK);
        x += 80;
        // 嵌套裁剪（外面还套着谱纸那一层）
        int ox = Math.round(x), oy = Math.round(y), ow = 64, oh = 26;
        c.textScaled("裁剪: 红=两框交集 蓝只在灰框内", ox, oy - 9, LABEL_SCALE, LABEL);
        c.pushClip(ox, oy, ow, oh);
        c.rect(ox - 20, oy - 20, ow + 40, oh + 40, 0xFFDCEBDC);
        c.quad(ox - 10, oy + oh + 10, ox + ow + 10, oy - 10, ox + ow + 10, oy - 4, ox - 10, oy + oh + 16, 0xFF4CAF50);
        c.text("clip clip clip clip clip", ox + 2, oy + 2, INK);
        c.pushClip(ox + 40, oy + 12, 40, 30); // 内框一半在外框外
        c.rect(ox + 30, oy + 4, 60, 50, RED);  // 应只在交集 (ox+40..ox+64, oy+12..oy+26) 里出现
        c.popClip();
        c.rect(ox + 52, oy - 6, 24, 10, 0xFF2060D0); // 弹出内框后仍受外框裁剪：只在 (ox+52..ox+64, oy..oy+4)
        c.popClip();
        outline(c, ox, oy, ow, oh, FRAME);
        outline(c, ox + 40, oy + 12, 40, 30, 0xFFFF9090);
    }

    /**
     * 测试图第三行：谱线间距是整数个物理像素的谱表（用 {@link ScoreCanvas#pixelScale()} 选尺寸）。
     * 「整像素」= 约 6 GUI 像素取整到物理像素；小 / 中 / 大 = 谱线间距 8 / 12 / 20 个物理像素（字形缩小约 4 / 2.7 / 1.6 倍，
     * 正好是 mipmap 的使用范围）。每段五条谱线应等距等粗，字形边缘平滑、细线不断。
     * 右边一排字形用饱和蓝和半透明蓝着色：图集透明处若不是白色，过滤 / mipmap 会在边缘压出一圈暗边。
     * y 为这一行标注的上沿，返回这一行的下沿。
     */
    private static float drawThirdRow(ScoreCanvas c, float x0, float y) {
        float ps = c.pixelScale();
        float sA = Math.max(1, Math.round(6f * ps)) / ps;
        float[] sizes = {sA, 8f / ps, 12f / ps, 20f / ps};
        String[] names = {"整像素 S=" + Math.round(sA * ps) + "px", "小 8px", "中 12px", "大 20px"};
        float sMax = 0;
        for (float s : sizes) {
            sMax = Math.max(sMax, s);
        }
        float top = y + 9 + 1.6f * sMax; // 高音谱号伸出第一线约 1.4 个间距
        float x = x0;
        for (int i = 0; i < sizes.length; i++) {
            c.textScaled(names[i], x, y, LABEL_SCALE, LABEL);
            x += staffFragment(c, x, top, sizes[i]) + 10;
        }
        // 着色：同一排字形，先饱和蓝、再半透明蓝，谱线间距 12 个物理像素
        float s = 12f / ps;
        c.textScaled("蓝 / 半透明蓝", x, y, LABEL_SCALE, LABEL);
        Glyph[] row = {Glyph.G_CLEF, Glyph.NOTEHEAD_BLACK, Glyph.ACCIDENTAL_SHARP, Glyph.NOTE_QUARTER_UP, Glyph.REST_QUARTER};
        for (int argb : new int[]{BLUE, BLUE_HALF}) {
            for (Glyph gl : row) {
                c.glyph(gl, x, top + 3 * s, s, argb);
                x += (gl.advance() + 0.6f) * s;
            }
            x += s;
        }
        return top + 5.8f * sMax;
    }

    /** 一小段谱表：谱号、下加一线带升号的 C4（上干）、G4（上干）、C5（下干）、小节线。谱线间距 s，返回宽度。 */
    private static float staffFragment(ScoreCanvas c, float x0, float top, float s) {
        Glyph nb = Glyph.NOTEHEAD_BLACK, sharp = Glyph.ACCIDENTAL_SHARP;
        float cx = x0 + 0.8f * s;
        float xC4 = cx + (Glyph.G_CLEF.advance() + 1.2f + sharp.right() + 0.25f) * s;
        float xG4 = xC4 + (nb.advance() + 1.8f) * s;
        float xC5 = xG4 + (nb.advance() + 1.8f) * s;
        float xBar = xC5 + (nb.advance() + 1.5f) * s;
        float barW = LEDGER * s;
        float w = xBar + barW - x0;
        for (int i = 0; i < 5; i++) {
            c.rect(x0, top + i * s - STAFF_LINE * s / 2, w, STAFF_LINE * s, INK);
        }
        c.rect(xBar, top, barW, 4 * s, INK);
        c.glyph(Glyph.G_CLEF, cx, top + 3 * s, s, INK);
        float y = top + 5 * s;
        c.rect(xC4 - 0.4f * s, y - LEDGER * s / 2, (nb.right() - nb.left() + 0.8f) * s, LEDGER * s, INK);
        c.glyph(sharp, xC4 - 0.25f * s - sharp.right() * s, y, s, INK);
        c.glyph(nb, xC4, y, s, INK);
        stemUp(c, nb, xC4, y, s, INK);
        y = top + 3 * s;
        c.glyph(nb, xG4, y, s, INK);
        stemUp(c, nb, xG4, y, s, INK);
        y = top + 1.5f * s;
        c.glyph(nb, xC5, y, s, INK);
        stemDown(c, nb, xC5, y, s, INK);
        return w;
    }

    private static void outline(ScoreCanvas c, float x, float y, float w, float h, int argb) {
        c.rect(x, y, w, 1, argb);
        c.rect(x, y + h - 1, w, 1, argb);
        c.rect(x, y + 1, 1, h - 2, argb);
        c.rect(x + w - 1, y + 1, 1, h - 2, argb);
    }

    private void drawParts(ScoreCanvas c, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        c.pushClip(x, y, w, h);
        List<EditorHost.InstrumentInfo> ins = host.instruments();
        List<Part> parts = score.parts();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            String name = p.name().isEmpty() ? c.translate("fifteen_key_ensemble.score.untitled") : p.name();
            int id = p.defaultInstrument();
            String insName = id >= 0 && id < ins.size() ? ins.get(id).name()
                    : format(c, "fifteen_key_ensemble.editor.unknown_instrument", id);
            String staff = c.translate("fifteen_key_ensemble.editor.staff." + p.staffType().name().toLowerCase(Locale.ROOT));
            c.text(format(c, "fifteen_key_ensemble.editor.part_line", i + 1, name, insName, staff, noteCounts[i]), x, y + i * 10, INK);
        }
        c.popClip();
    }

    private void drawButtons(ScoreCanvas c, int x, int mouseX, int mouseY) {
        String play = c.translate("fifteen_key_ensemble.editor.play_scale");
        String save = c.translate(saving ? "fifteen_key_ensemble.editor.saving" : "fifteen_key_ensemble.editor.save");
        playX = x;
        playW = c.textWidth(play) + 16;
        saveX = playX + playW + 6;
        saveW = c.textWidth(save) + 16;
        button(c, play, playX, playW, playEnabled(), mouseX, mouseY);
        button(c, save, saveX, saveW, !saving, mouseX, mouseY);
        if (messageKey != null) {
            c.text(c.translate(messageKey), saveX + saveW + 8, buttonY + 3, messageOk ? OK : ERR);
        }
    }

    private void button(ScoreCanvas c, String text, int bx, int bw, boolean enabled, int mouseX, int mouseY) {
        int color = !enabled ? BTN_OFF : inside(mouseX, mouseY, bx, buttonY, bw) ? BTN_HOVER : BTN;
        c.rect(bx, buttonY, bw, BUTTON_H, color);
        c.text(text, bx + 8, buttonY + 3, BTN_TEXT);
    }

    /** 按语言文件里的格式串（%1$s 之类）填参数；格式串有误时原样返回。 */
    private static String format(ScoreCanvas c, String key, Object... args) {
        String pattern = c.translate(key);
        try {
            return String.format(pattern, args);
        } catch (IllegalFormatException e) {
            return pattern;
        }
    }
}
