package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

/**
 * 编辑器的界面逻辑（与 Minecraft 无关）。各版本的 Screen 外壳只负责把事件原样转进来、提供画布和 {@link EditorHost}。
 * 坐标都是 GUI 坐标；键码是 GLFW 键码，modifiers 是 GLFW 修饰键位（Shift = 1，Ctrl = 2，Alt = 4）。
 * 各输入方法返回 true 表示界面已经处理了这个输入（外壳不要再做默认处理，例如 Esc 关闭界面）。
 */
public interface EditorUi extends EditorListener {
    /** 窗口大小变化（含第一次显示）。 */
    void resize(int width, int height);

    /** 每帧调用一次。 */
    void render(ScoreCanvas canvas, int mouseX, int mouseY);

    /** 每游戏刻（1/20 秒）调用一次。 */
    void tick();

    boolean mouseClicked(double x, double y, int button);

    boolean mouseReleased(double x, double y, int button);

    boolean mouseDragged(double x, double y, int button, double dx, double dy);

    boolean mouseScrolled(double x, double y, double delta);

    boolean keyPressed(int keyCode, int scanCode, int modifiers);

    boolean keyReleased(int keyCode, int scanCode, int modifiers);

    boolean charTyped(char ch, int modifiers);

    /** 界面即将关闭：停止试听；有没保存的改动就调用 {@link EditorHost#save}。 */
    void onClose();
}
