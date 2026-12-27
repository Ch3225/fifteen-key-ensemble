package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.NoteRef;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.engrave.offline.Java2DScoreCanvas;
import io.github.ch3225.fifteenkey.core.score.Score;

import java.nio.file.Path;
import java.util.function.Consumer;

import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.H;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.Q;
import static io.github.ch3225.fifteenkey.core.editor.UiFixtures.W;

/**
 * 离线截图：像外壳一样驱动 {@link ScoreEditorUi}（resize、模拟鼠标/键盘、render），把界面画成 PNG。
 * 用法：java [-Dfifteen_key_ensemble.langDir=…] RenderEditor [输出目录=D:\tmp\U]
 */
public final class RenderEditor {
    private static Path out;

    static void setOut(Path dir) {
        out = dir;
    }

    /** 直接用公共的离线画布（它自己挑能显示简体中文的字体）；wide 时文字横向放宽 30%，用来证明布局只依赖 textWidth。 */
    static Java2DScoreCanvas canvas(int w, int h, int scale, boolean wide) throws Exception {
        Java2DScoreCanvas c = new Java2DScoreCanvas(w, h, scale, UiFixtures.ATLAS, null);
        if (wide) c.setTextStretch(1.3f);
        c.loadLang(UiFixtures.LANG_DIR.resolve("zh_cn.json"));
        return c;
    }

    /** 假的游戏画面背景（让半透明面板看得出来）。 */
    static void background(ScoreCanvas c, int w, int h) {
        c.fill(0, 0, w, h, 0xFF4A6B3F);
        for (int y = 0; y < h; y += 16) {
            for (int x = (y / 16 % 2) * 16; x < w; x += 32) c.fill(x, y, x + 16, y + 16, 0xFF557A48);
        }
    }

    /** 一张截图的场景：先渲染一次建立布局，再执行操作，最后在 (mx, my) 处渲染并保存。 */
    static final class Scene {
        final FakeHostClock env = new FakeHostClock();
        final ScoreEditorUi ui;
        final int w, h, scale;
        boolean wide;

        Scene(Score s, int w, int h, int scale) throws Exception {
            this.w = w;
            this.h = h;
            this.scale = scale;
            ui = new ScoreEditorUi(s, env.host, env.clock);
            ui.resize(w, h);
            frame(-1, -1);
        }

        /** 渲染一帧到草稿画布（相当于游戏里的一帧，用于更新布局）。 */
        void frame(int mx, int my) throws Exception {
            ui.render(canvas(w, h, scale, wide), mx, my);
        }

        void mode(EditorMode m) throws Exception {
            ui.setMode(m);
            frame(-1, -1);
        }

        void click(float x, float y, int button) throws Exception {
            ui.mouseClicked(x, y, button);
            ui.mouseReleased(x, y, button);
            frame((int) x, (int) y);
        }

        void ctrlClick(float x, float y) throws Exception {
            ui.keyPressed(Keys.LEFT_CONTROL, 0, Keys.MOD_CONTROL);
            click(x, y, 0);
            ui.keyReleased(Keys.LEFT_CONTROL, 0, 0);
        }

        void key(int k, int mods) throws Exception {
            ui.keyPressed(k, 0, mods);
            ui.keyReleased(k, 0, 0);
            frame(-1, -1);
        }

        float[] head(int voice, int tick, int midi) {
            return ui.paper.headCenter(new NoteRef(ui.part, voice, tick, midi));
        }

        void clickHead(int voice, int tick, int midi) throws Exception {
            float[] p = head(voice, tick, midi);
            click(p[0], p[1], 0);
        }

        void clickCenter(UiRect r) throws Exception {
            click(r.x() + r.w() / 2f, r.y() + r.h() / 2f, 0);
        }

        void save(String name, int mx, int my) throws Exception {
            Java2DScoreCanvas c = canvas(w, h, scale, wide);
            background(c, w, h);
            ui.render(c, mx, my);
            Path p = out.resolve(name + ".png");
            c.save(p);
            System.out.println(p);
        }
    }

    static final class FakeHostClock {
        final UiFixtures.FakeHost host = new UiFixtures.FakeHost();
        final UiFixtures.FakeClock clock = new UiFixtures.FakeClock();
    }

    static void scene(String name, Score s, int w, int h, int scale, boolean wide, Consumer<Scene> setup, int[] mouse)
            throws Exception {
        Scene sc = new Scene(s, w, h, scale);
        sc.wide = wide;
        sc.frame(-1, -1);
        int[] m = mouse == null ? new int[]{-1, -1} : mouse;
        if (setup != null) setup.accept(sc);
        sc.save(name, m[0], m[1]);
    }

    interface Step {
        void run(Scene s) throws Exception;
    }

    static Consumer<Scene> steps(Step st) {
        return s -> {
            try {
                st.run(s);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    public static void main(String[] args) throws Exception {
        out = Path.of(args.length > 0 ? args[0] : "D:\\tmp\\U");
        Score tw = UiFixtures.twinkle();

        // ---------------------------------------------------------------- 三种模式（决策 #9）
        // (v1) 浏览：播放位置在第 3 小节第 2 拍（点谱面设置），无预览音符
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.clickHead(0, 2 * W + Q, 65);
            float[] p = s.ui.paper.pointFor(5 * W + Q, 0, 4);
            s.save("v1_view_marker_mid", Math.round(p[0] + 2), Math.round(p[1]));
        }
        // (v2) 浏览模式下鼠标停在不可用的时值按钮上
        {
            Scene s = new Scene(tw, 640, 360, 3);
            UiRect q = s.ui.toolbar.durations[2].rect;
            s.save("v2_view_toolbar_disabled", q.x() + 4, q.y() + 4);
        }
        // (s1) 选择：三个音选中（点 + Ctrl+点 ×2），播放位置在第 2 小节开头
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.ui.setPlayPos(W);
            s.mode(EditorMode.SELECT);
            s.clickHead(0, 2 * Q, 67);
            float[] b = s.head(0, 3 * Q, 67), c = s.head(0, W + H, 67);
            s.ctrlClick(b[0], b[1]);
            s.ctrlClick(c[0], c[1]);
            s.save("s1_select_three", -1, -1);
        }
        // (s2) 选择：正在拉框（跨两行），松开前
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.mode(EditorMode.SELECT);
            float[] a = s.head(0, 2 * W + H, 64);
            float[] b = s.head(0, 6 * W + Q, 67); // 第二行
            float x0 = a[0] - 8, y0 = a[1] - 22, x1 = b[0] + 30, y1 = b[1] + 14;
            s.ui.mouseClicked(x0, y0, 0);
            for (int i = 1; i <= 6; i++) s.ui.mouseDragged(x0 + (x1 - x0) * i / 6f, y0 + (y1 - y0) * i / 6f, 0, 0, 0);
            s.save("s2_select_box_dragging", Math.round(x1), Math.round(y1));
        }
        // (s3) 选择：复制第 1 小节（Ctrl+A 不用，框住第 1 小节的四个音），点第 9 小节空白处，粘贴两次
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.mode(EditorMode.SELECT);
            float[] a = s.head(0, 0, 60), b = s.head(0, 3 * Q, 67);
            s.ui.mouseClicked(a[0] - 6, a[1] + 8, 0);
            for (int i = 1; i <= 4; i++) {
                s.ui.mouseDragged(a[0] - 6 + (b[0] + 6 - a[0] + 6) * i / 4f, a[1] + 8 + (b[1] - 6 - a[1] - 8) * i / 4f,
                        0, 0, 0);
            }
            s.ui.mouseReleased(b[0] + 6, b[1] - 6, 0);
            s.frame(-1, -1);
            s.key(Keys.C, Keys.MOD_CONTROL);
            float[] p = s.ui.paper.pointFor(8 * W, 0, 4);
            s.click(p[0] + 1, p[1], 0);
            s.key(Keys.V, Keys.MOD_CONTROL);
            s.key(Keys.V, Keys.MOD_CONTROL);
            s.save("s3_select_after_paste", -1, -1);
        }
        // (i1) 插入：悬停显示预览音符（第 3 小节第 3 拍 D5）
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.mode(EditorMode.INSERT);
            float[] p = s.ui.paper.pointFor(2 * W + H, 0, 7);
            s.save("i1_insert_ghost", Math.round(p[0] + 2), Math.round(p[1]));
        }
        // (i2) 插入：刚放下一个音再按两次 ↑
        {
            Scene s = new Scene(EditorDefaults.blankScore(), 640, 360, 3);
            float[] p = s.ui.paper.pointFor(Q, 0, 2);
            s.click(p[0] + 1, p[1], 0);
            s.key(Keys.UP, 0);
            s.key(Keys.UP, 0);
            s.save("i2_insert_nudged", -1, -1);
        }
        // (p1) 播放中：播放位置在第 2 小节第 2 拍，播放线已走到后面
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.clickHead(0, W + Q, 69);
            s.ui.keyPressed(Keys.SPACE, 0, 0);
            s.env.clock.advanceMillis(2600);
            s.ui.tick();
            s.save("p1_playing_marker", -1, -1);
        }
        // (g) 最小 427×240：三种模式、放宽文字
        scene("g_small_427x240_view", tw, 427, 240, 3, false, null, null);
        scene("g_small_427x240_select_wide", tw, 427, 240, 3, true, steps(s -> s.mode(EditorMode.SELECT)), null);
        scene("g_small_427x240_insert", tw, 427, 240, 3, false, steps(s -> s.mode(EditorMode.INSERT)), null);
        {
            Scene s = new Scene(tw, 427, 240, 3);
            s.clickCenter(s.ui.side.instrument.rect);
            s.save("g_small_dropdown", -1, -1);
        }
        // (f) 三个声部，选中两行谱表的钢琴，选择模式框选两行谱表
        {
            Scene s = new Scene(UiFixtures.threeParts(), 640, 360, 3);
            s.clickCenter(s.ui.side.partRow(1));
            s.mode(EditorMode.SELECT);
            s.key(Keys.A, Keys.MOD_CONTROL);
            s.save("f_grand_select_all", -1, -1);
        }
        // ---------------------------------------------------------------- 原有场景（按需要的模式）
        scene("a_idle_640x360", tw, 640, 360, 3, false, null, null);
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.mode(EditorMode.INSERT);
            s.ui.keyPressed(Keys.KEY_0 + 4, 0, 0);
            s.ui.keyPressed(Keys.PERIOD, 0, 0);
            s.clickCenter(s.ui.toolbar.sharp.rect);
            float[] p = s.ui.paper.pointFor(W + 3 * Q, 0, 3);
            s.save("b2_insert_sharp_dotted", Math.round(p[0] + 2), Math.round(p[1]));
        }
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.mode(EditorMode.INSERT);
            s.ui.keyPressed(Keys.KEY_0, 0, 0);
            float[] p = s.ui.paper.pointFor(5 * W, 0, 4);
            s.save("o_insert_rest_hover", Math.round(p[0] + 2), Math.round(p[1]));
        }
        {
            Scene s = new Scene(tw, 640, 360, 3);
            s.clickCenter(s.ui.side.key.rect);
            s.save("e_key_dropdown", -1, -1);
        }
        scene("h_960x540_scale2", UiFixtures.threeParts(), 960, 540, 2, false, null, null);
        scene("k_blank", EditorDefaults.blankScore(), 640, 360, 3, false, null, null);
        {
            Scene s = new Scene(UiFixtures.longScore(60), 640, 360, 3);
            s.ui.paper.setScroll(s.ui.paper.maxScroll() / 2);
            s.save("l_long_scrolled", -1, -1);
        }
        scene("n_1920x1080_scale1", UiFixtures.longScore(24), 1920, 1080, 1, false, null, null);
        System.out.println("done");
    }
}
