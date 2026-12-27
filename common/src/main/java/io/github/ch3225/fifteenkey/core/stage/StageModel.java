package io.github.ch3225.fifteenkey.core.stage;

/**
 * 琴台上会动的部分：十五根音条、谱架和谱子（会翻页）、右侧的小齿轮和灯、乐器头上的小音符，以及乐器各自的位置。
 * 不会动的台阶在方块模型里（tools/gen_music_box.py，尺寸要和这里一致）。
 *
 * <p>坐标单位是 1/16 格，原点在方块的左下后角：x 向右、y 向上、z 朝着放置的人（人面对琴台时看到的左右）。
 * 贴图 {@code textures/entity/music_box_stage.png}（{@value #TEX_W}×{@value #TEX_H}），分区见各常量。</p>
 */
public final class StageModel {
    public static final int TEX_W = 64;
    public static final int TEX_H = 32;
    /** 最多画几件乐器。 */
    public static final int MAX_ITEMS = 8;

    // 贴图分区（像素，左上角）
    private static final int[] TEX_BRASS = {0, 0};
    private static final int[] TEX_LIT = {16, 0};
    private static final int[] TEX_WOOD = {32, 0};
    private static final int[] TEX_PAPER = {48, 0};
    /** 小音符 6×7（四周留了一圈透明）。 */
    private static final int[] TEX_NOTE = {57, 1};
    /** 一小块纯白 4×4：灯和轮毂直接按颜色画。 */
    private static final int[] TEX_PLAIN = {58, 10};
    /** 谱面每种 10×10，从 (0,16) 起横着排。 */
    private static final int PAGE_V = 16;
    private static final int PAGE_PX = 10;
    private static final int PAGE_KINDS = 6;

    // 音条：每级台阶五根，最低的五个音在最上面一级（与十五键界面从上到下的顺序相同）
    private static final float[] STEP_Y = {8f, 5.5f, 3f};
    private static final float[] STEP_Z = {4.4f, 8.2f, 12f};
    private static final float BAR_X = 1.85f;
    private static final float BAR_PITCH = 2.6f;
    private static final float BAR_W = 1.9f;
    private static final float BAR_D = 3.1f;
    private static final float PAD = 0.25f;
    private static final float BAR_H = 0.95f;
    private static final float BAR_JUMP = 1.3f;

    // 谱架：立在三排键后面的台子上，绕底边向后仰；从正上方看不和琴键重叠
    private static final float STAND_Y = 9.8f;
    private static final float STAND_Z = 2.2f;
    private static final double STAND_TILT = Math.toRadians(-12);
    private static final float BOARD_W = 5.4f;
    private static final float BOARD_H = 6f;
    private static final float PAGE_W = 4.95f;
    private static final float PAGE_Y0 = 0.7f;
    private static final float PAGE_Y1 = 5.65f;
    private static final float PAGE_Z = 0.3f;
    /** 翻起来的那一页分几条画（弯的）。 */
    private static final int STRIPS = 5;
    private static final double CURL = 0.55;

    // 乐器：在谱架上方围成一个左右宽、前后窄、偏后的椭圆，转到前面时也不挡谱子
    private static final float RING_Y = 22f;
    private static final float RING_Z = 4.5f;
    private static final float RING_RX = 9.6f;
    private static final float RING_RZ = 5.2f;
    private static final float ITEM = 5.4f;

    // 齿轮：贴在右侧板上（红石从这一侧输出），轴朝右；轮盘是两个错开 45° 的方块，四根穿过轴心的条是八个齿
    private static final float GEAR_X = 15.02f;
    private static final float GEAR_Y = 4.5f;
    private static final float GEAR_Z = 5.2f;
    private static final float GEAR_R = 2.35f;
    private static final float GEAR_BODY = 1.3f;
    private static final float TOOTH_W = 0.45f;
    private static final float HUB = 0.8f;
    private static final float LAMP = 0.5f;
    private static final int HUB_COLOR = 0x2C1E16;
    private static final int LAMP_OFF = 0x601C18;
    private static final int LAMP_ON = 0xFF281E;
    private static final int LAMP_HOT = 0xFFD078;

    private static final int[] NOTE_COLORS = {0x59B32C, 0xE0A100, 0xD8492B, 0xB0329C, 0x4A4FD0, 0x1D9ED0, 0x17A877, 0x8FB300};
    private static final int WHITE = 0xFFFFFF;

    private StageModel() {
    }

    // ======================= 画 =======================

    /** 音条、齿轮和谱架。notes = null 表示没在播放；hasScore = 音乐盒里有谱子（没有时谱架是空的）。 */
    public static void drawStage(StageCanvas c, StageView view, StageNotes notes, boolean hasScore, long now) {
        Frame f = new Frame();
        for (int i = 0; i < StageNotes.BARS; i++) {
            float e = notes == null ? 0 : notes.bar(i, now);
            float x = BAR_X + BAR_PITCH * (i % 5);
            float y = STEP_Y[i / 5] + PAD + BAR_JUMP * e;
            float z = STEP_Z[i / 5];
            box(c, f, x, y, z, x + BAR_W, y + BAR_H, z + BAR_D, e > 0.25f ? TEX_LIT : TEX_BRASS, e);
        }
        drawGear(c, view);
        f.translate(8, STAND_Y, STAND_Z);
        f.rotateX(STAND_TILT);
        box(c, f, -BOARD_W, 0, -0.5f, BOARD_W, BOARD_H, 0, TEX_WOOD, 0);
        box(c, f, -BOARD_W, 0, 0, BOARD_W, 0.65f, 1.1f, TEX_BRASS, 0);
        if (hasScore) {
            drawBook(c, f, view);
        }
    }

    /** 右侧的小齿轮和中间的灯（决策 #41）：齿轮从右边看是顺时针转，轮毂和灯不跟着转。 */
    private static void drawGear(StageCanvas c, StageView view) {
        for (int k = 0; k < 4; k++) {
            Frame f = new Frame();
            f.translate(0, GEAR_Y, GEAR_Z);
            f.rotateX(k * Math.PI / 4 - view.gear());
            box(c, f, GEAR_X, -TOOTH_W, -GEAR_R, GEAR_X + 0.56f, TOOTH_W, GEAR_R, TEX_BRASS, WHITE, 0);
            if (k < 2) {
                // 朝外的面只错开一点点：重叠的地方不会闪，也不会露出一条条亮边（四根条只在轮盘底下互相重叠）
                box(c, f, GEAR_X, -GEAR_BODY, -GEAR_BODY, GEAR_X + 0.6f - k * 0.02f, GEAR_BODY, GEAR_BODY, TEX_BRASS,
                        WHITE, 0);
            }
        }
        Frame still = new Frame();
        box(c, still, GEAR_X + 0.5f, GEAR_Y - HUB, GEAR_Z - HUB, GEAR_X + 0.8f, GEAR_Y + HUB, GEAR_Z + HUB, TEX_PLAIN,
                HUB_COLOR, 0);
        float e = view.lamp();
        int rgb = mix(mix(LAMP_OFF, LAMP_ON, e), LAMP_HOT, view.lampHot() * 0.75f);
        box(c, still, GEAR_X + 0.7f, GEAR_Y - LAMP, GEAR_Z - LAMP, GEAR_X + 0.92f, GEAR_Y + LAMP, GEAR_Z + LAMP,
                TEX_PLAIN, rgb, e);
    }

    private static int mix(int a, int b, float t) {
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int x = a >> shift & 255;
            int y = b >> shift & 255;
            out |= Math.round(x + (y - x) * Math.max(0, Math.min(1, t))) << shift;
        }
        return out;
    }

    private static void drawBook(StageCanvas c, Frame f, StageView view) {
        box(c, f, -PAGE_W - 0.05f, PAGE_Y0, 0, -0.05f, PAGE_Y1, PAGE_Z, TEX_PAPER, 0);
        box(c, f, 0.05f, PAGE_Y0, 0, PAGE_W + 0.05f, PAGE_Y1, PAGE_Z, TEX_PAPER, 0);
        float z = PAGE_Z + 0.04f;
        page(c, f, view.lowSpread() * 2, -PAGE_W - 0.05f, z);
        page(c, f, view.highSpread() * 2 + 1, 0.05f, z);
        if (!view.flipping()) {
            return;
        }
        // 翻起来的一页：正面是前两页的右页，背面是后两页的左页；靠书脊的部分先抬起来，外缘落在后面
        double angle = view.flipAngle();
        float px = 0;
        float pz = z + 0.05f;
        float w = PAGE_W / STRIPS;
        int front = view.lowSpread() * 2 + 1;
        int back = view.highSpread() * 2;
        for (int k = 0; k < STRIPS; k++) {
            double a = angle + CURL * Math.sin(angle) * (1 - (2.0 * k + 1) / STRIPS);
            float dx = (float) Math.cos(a) * w;
            float dz = (float) Math.sin(a) * w;
            float nx = (float) -Math.sin(a);
            float nz = (float) Math.cos(a);
            float t0 = k / (float) STRIPS;
            float t1 = (k + 1) / (float) STRIPS;
            float o = 0.03f; // 正反两面错开一点，免得闪
            strip(c, f, px + nx * o, pz + nz * o, dx, dz, front, t0, t1, nx, nz, false);
            strip(c, f, px - nx * o, pz - nz * o, dx, dz, back, 1 - t0, 1 - t1, -nx, -nz, true);
            px += dx;
            pz += dz;
        }
    }

    /** 平放的一页，左边缘在 x。 */
    private static void page(StageCanvas c, Frame f, int number, float x, float z) {
        float[] q = {x, PAGE_Y0, z, x + PAGE_W, PAGE_Y0, z, x + PAGE_W, PAGE_Y1, z, x, PAGE_Y1, z};
        emitPage(c, f, q, number, 0, 1, 0, 1);
    }

    /** 翻起来的一页里的一条：从 (x, z) 往 (dx, dz) 方向，贴图取第 number 页的 t0..t1。 */
    private static void strip(StageCanvas c, Frame f, float x, float z, float dx, float dz, int number, float t0, float t1,
                              float nx, float nz, boolean back) {
        float[] q = back
                ? new float[]{x + dx, PAGE_Y0, z + dz, x, PAGE_Y0, z, x, PAGE_Y1, z, x + dx, PAGE_Y1, z + dz}
                : new float[]{x, PAGE_Y0, z, x + dx, PAGE_Y0, z + dz, x + dx, PAGE_Y1, z + dz, x, PAGE_Y1, z};
        emitPage(c, f, q, number, back ? t1 : t0, back ? t0 : t1, nx, nz);
    }

    private static void emitPage(StageCanvas c, Frame f, float[] q, int number, float t0, float t1, float nx, float nz) {
        int kind = Math.floorMod(number * 5 + number / PAGE_KINDS, PAGE_KINDS);
        float u = kind * PAGE_PX;
        f.quad(c, q, (u + t0 * PAGE_PX) / TEX_W, PAGE_V / (float) TEX_H, (u + t1 * PAGE_PX) / TEX_W,
                (PAGE_V + PAGE_PX) / (float) TEX_H, nx, 0, nz, WHITE, 0);
    }

    // ======================= 乐器 =======================

    /** 一共 n 件时一件有多大（1/16 格）。 */
    public static float itemSize(int n) {
        return n > 5 ? ITEM * 0.84f : ITEM;
    }

    /** 第 i 件（共 n 件）的中心，写进 out（x, y, z，单位 1/16 格）；sinceOn = 上次起音过了多久（秒），刚起音时跳一下。 */
    public static void itemCenter(StageView view, int i, int n, double sinceOn, float[] out) {
        double a = view.angle() + 2 * Math.PI * i / n;
        float k = n > 5 ? 1.1f : 1;
        double hop = sinceOn < 0.3 ? Math.sin(sinceOn / 0.3 * Math.PI) * 0.9 : 0;
        out[0] = 8 + (float) Math.cos(a) * RING_RX * k;
        out[1] = RING_Y + (float) (Math.sin(view.time() * 1.2 + i * 1.7) * 0.4 + hop);
        out[2] = RING_Z + (float) Math.sin(a) * RING_RZ * k;
    }

    /**
     * 乐器头上的小音符：在以乐器中心为原点、朝着镜头的坐标系里画（x 向右、y 向上、z 朝镜头，单位 1/16 格）。
     *
     * @param size    乐器的大小（{@link #itemSize}）
     * @param e       这个声部在响的程度（{@link StageNotes#part}）
     * @param sinceOn 上次起音过了多久（秒）：刚起音时从乐器上升起来
     */
    public static void drawNote(StageCanvas c, int part, float size, float e, double sinceOn) {
        if (e <= 0) {
            return;
        }
        float w = 2.6f * Math.min(1, e * 1.6f);
        float h = w * 7 / 6;
        float x = size * 0.36f;
        float y = size * 0.5f + (float) Math.min(1.2, sinceOn * 2.4);
        float z = 0.8f;
        new Frame().quad(c, new float[]{x, y, z, x + w, y, z, x + w, y + h, z, x, y + h, z},
                TEX_NOTE[0] / (float) TEX_W, TEX_NOTE[1] / (float) TEX_H, (TEX_NOTE[0] + 6) / (float) TEX_W,
                (TEX_NOTE[1] + 7) / (float) TEX_H, 0, 0, 1, NOTE_COLORS[Math.floorMod(part, NOTE_COLORS.length)], 1);
    }

    // ======================= 几何 =======================

    /** 长方体六个面；贴图从分区左上角起按尺寸取（1 像素 = 1/16 格，不足 1 像素的取 1 像素）。 */
    private static void box(StageCanvas c, Frame f, float x0, float y0, float z0, float x1, float y1, float z1,
                            int[] tex, float glow) {
        box(c, f, x0, y0, z0, x1, y1, z1, tex, WHITE, glow);
    }

    /** 同上，rgb = 叠在贴图上的颜色。 */
    private static void box(StageCanvas c, Frame f, float x0, float y0, float z0, float x1, float y1, float z1,
                            int[] tex, int rgb, float glow) {
        float w = x1 - x0;
        float h = y1 - y0;
        float d = z1 - z0;
        face(c, f, new float[]{x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1}, tex, w, h, 0, 0, 1, rgb, glow);
        face(c, f, new float[]{x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0}, tex, w, h, 0, 0, -1, rgb, glow);
        face(c, f, new float[]{x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1}, tex, d, h, 1, 0, 0, rgb, glow);
        face(c, f, new float[]{x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0}, tex, d, h, -1, 0, 0, rgb, glow);
        face(c, f, new float[]{x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0}, tex, w, d, 0, 1, 0, rgb, glow);
        face(c, f, new float[]{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, tex, w, d, 0, -1, 0, rgb, glow);
    }

    private static void face(StageCanvas c, Frame f, float[] q, int[] tex, float w, float h, float nx, float ny, float nz,
                             int rgb, float glow) {
        float pw = Math.max(1, Math.min(tex == TEX_PAPER ? 8 : tex == TEX_PLAIN ? 4 : 16, w));
        float ph = Math.max(1, Math.min(tex == TEX_PLAIN ? 4 : 16, h));
        f.quad(c, q, tex[0] / (float) TEX_W, tex[1] / (float) TEX_H, (tex[0] + pw) / TEX_W, (tex[1] + ph) / TEX_H,
                nx, ny, nz, rgb, glow);
    }

    /** 平移 + 旋转。 */
    private static final class Frame {
        private final float[] m = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};

        void translate(float x, float y, float z) {
            for (int r = 0; r < 3; r++) {
                m[r * 4 + 3] += m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z;
            }
        }

        void rotateX(double a) {
            float s = (float) Math.sin(a);
            float k = (float) Math.cos(a);
            for (int r = 0; r < 3; r++) {
                float y = m[r * 4 + 1];
                float z = m[r * 4 + 2];
                m[r * 4 + 1] = y * k + z * s;
                m[r * 4 + 2] = -y * s + z * k;
            }
        }

        void quad(StageCanvas c, float[] q, float u0, float v0, float u1, float v1, float nx, float ny, float nz,
                  int rgb, float glow) {
            float[] out = new float[12];
            for (int i = 0; i < 4; i++) {
                for (int r = 0; r < 3; r++) {
                    out[i * 3 + r] = m[r * 4] * q[i * 3] + m[r * 4 + 1] * q[i * 3 + 1] + m[r * 4 + 2] * q[i * 3 + 2]
                            + m[r * 4 + 3];
                }
            }
            c.quad(out, u0, v0, u1, v1, m[0] * nx + m[1] * ny + m[2] * nz, m[4] * nx + m[5] * ny + m[6] * nz,
                    m[8] * nx + m[9] * ny + m[10] * nz, rgb, glow);
        }
    }
}
