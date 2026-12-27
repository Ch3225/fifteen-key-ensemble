package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * 单行输入框。获得焦点后接收字符；Enter 确认（调用 onCommit），Esc 取消（恢复原文）。
 * 没有焦点时显示的内容由调用方每帧通过 {@link #sync} 从乐谱同步。
 */
final class TextField {
    UiRect rect = UiRect.EMPTY;
    private String text = "";
    private String original = "";
    private int caret;
    private boolean focused;
    private final int maxLength;
    private final IntPredicate accept;
    private final Consumer<String> onCommit;
    /** 内容为空且没有焦点时显示的灰字（已翻译）。 */
    String placeholder = "";

    TextField(int maxLength, IntPredicate accept, Consumer<String> onCommit) {
        this.maxLength = maxLength;
        this.accept = accept;
        this.onCommit = onCommit;
    }

    String text() {
        return text;
    }

    boolean focused() {
        return focused;
    }

    /** 没有焦点时把显示内容同步为 value。 */
    void sync(String value) {
        if (!focused) text = value == null ? "" : value;
    }

    void focus() {
        if (focused) return;
        focused = true;
        original = text;
        caret = text.length();
    }

    /** 确认：失去焦点并提交（内容没变也提交，由调用方判断是否真的改动）。 */
    void commit() {
        if (!focused) return;
        focused = false;
        onCommit.accept(text);
    }

    /** 取消：恢复获得焦点前的内容。 */
    void cancel() {
        if (!focused) return;
        focused = false;
        text = original;
    }

    /** 有焦点时处理按键；返回 true（有焦点时一律吞掉按键）。 */
    boolean keyPressed(int key, int mods) {
        if (!focused) return false;
        switch (key) {
            case Keys.ENTER, Keys.KP_ENTER -> commit();
            case Keys.ESCAPE -> cancel();
            case Keys.BACKSPACE -> {
                if (caret > 0) {
                    int from = text.offsetByCodePoints(caret, -1);
                    text = text.substring(0, from) + text.substring(caret);
                    caret = from;
                }
            }
            case Keys.DELETE -> {
                if (caret < text.length()) {
                    int to = text.offsetByCodePoints(caret, 1);
                    text = text.substring(0, caret) + text.substring(to);
                }
            }
            case Keys.LEFT -> {
                if (caret > 0) caret = text.offsetByCodePoints(caret, -1);
            }
            case Keys.RIGHT -> {
                if (caret < text.length()) caret = text.offsetByCodePoints(caret, 1);
            }
            case Keys.HOME -> caret = 0;
            case Keys.END -> caret = text.length();
            default -> {
            }
        }
        return true;
    }

    /** 有焦点时输入字符。 */
    boolean charTyped(char ch) {
        if (!focused) return false;
        if (Character.isISOControl(ch) || !accept.test(ch)) return true;
        if (text.codePointCount(0, text.length()) >= maxLength) return true;
        text = text.substring(0, caret) + ch + text.substring(caret);
        caret++;
        return true;
    }

    void draw(ScoreCanvas c, int mx, int my, boolean caretOn) {
        if (rect.isEmpty()) return;
        Gfx.block(c, rect, UiTheme.WELL);
        if (focused) Gfx.outline(c, rect, UiTheme.ACCENT);
        else if (rect.contains(mx, my)) Gfx.outline(c, rect, UiTheme.BUTTON_HOVER);
        int pad = 3;
        int inner = rect.w() - 2 * pad;
        int ty = rect.y() + UiTheme.textDy(rect.h());
        if (!focused) {
            if (text.isEmpty()) Gfx.textLeft(c, placeholder, rect, pad, UiTheme.TEXT_DISABLED);
            else Gfx.textLeft(c, text, rect, pad, UiTheme.TEXT);
            return;
        }
        // 有焦点：显示光标前能放下的那一段（光标总在可见范围内）
        String before = text.substring(0, caret);
        int start = 0;
        while (start < before.length() && c.textWidth(before.substring(start)) > inner - 2) {
            start = before.offsetByCodePoints(start, 1);
        }
        String shown = Gfx.fit(c, text.substring(start), inner);
        if (shown.endsWith(Gfx.ELLIPSIS) && c.textWidth(text.substring(start)) > inner) {
            // 光标后面放不下的部分直接裁掉，不加省略号（输入时省略号会挡住光标）
            String tail = text.substring(start);
            int n = tail.length();
            while (n > 0 && c.textWidth(tail.substring(0, n)) > inner) n--;
            shown = tail.substring(0, n);
        }
        c.text(shown, rect.x() + pad, ty, UiTheme.TEXT);
        if (caretOn) {
            int cx = rect.x() + pad + c.textWidth(before.substring(start));
            c.fill(cx, ty - 1, cx + 1, ty + 8, UiTheme.ACCENT);
        }
    }
}
