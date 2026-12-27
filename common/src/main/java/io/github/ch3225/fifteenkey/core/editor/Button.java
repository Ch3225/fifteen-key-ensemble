package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;

/**
 * 扁平按钮：图标或文字，可带按键提示（图标右侧的小字）与悬停提示。
 * 文字在布局时（已翻译）写进来；rect 为空时不显示、不响应。
 */
final class Button {
    /** 图标：在 area 里用 argb 画。 */
    interface Icon {
        void draw(ScoreCanvas c, UiRect area, int argb);
    }

    UiRect rect = UiRect.EMPTY;
    Icon icon;
    /** 文字（与图标二选一；都有时图标在左）。 */
    String label;
    /** 按键提示，显示在图标右侧；showHint 为 false 时不画。 */
    String hint;
    boolean showHint;
    /** 悬停提示（一行）。 */
    String tooltip;
    boolean selected;
    boolean enabled = true;
    /** 危险状态（例如"再点一次确认删除"）：红底。 */
    boolean danger;
    /** 不画底色（列表行里的小按钮）。 */
    boolean flat;
    /** 只有文字的按钮：文字居中时右边让出这么宽（给外面画在按钮右边的小三角留地方）。 */
    int labelPadRight;
    final Runnable action;

    Button(Runnable action) {
        this.action = action;
    }

    boolean hit(double mx, double my) {
        return rect.contains(mx, my);
    }

    /** 点击：可用时执行动作。返回是否落在按钮上（不可用时也吞掉这次点击）。 */
    boolean click(double mx, double my) {
        if (!hit(mx, my)) return false;
        if (enabled && action != null) action.run();
        return true;
    }

    void draw(ScoreCanvas c, int mx, int my) {
        if (rect.isEmpty()) return;
        boolean hover = enabled && rect.contains(mx, my);
        int bg;
        if (danger) bg = UiTheme.ERROR;
        else if (selected) bg = UiTheme.ACCENT;
        else if (hover) bg = UiTheme.BUTTON_HOVER;
        else bg = flat ? 0 : UiTheme.BUTTON;
        if (bg != 0) Gfx.block(c, rect, bg);
        int fg = !enabled ? UiTheme.TEXT_DISABLED : UiTheme.TEXT;
        int sub = selected || danger ? UiTheme.TEXT : UiTheme.TEXT_SECONDARY;
        if (icon != null) {
            UiRect ia = label == null && !(showHint && hint != null) ? rect : new UiRect(rect.x(), rect.y(), rect.h(), rect.h());
            icon.draw(c, ia, fg);
            int tx = ia.right();
            if (label != null) {
                Gfx.textLeft(c, label, new UiRect(tx, rect.y(), rect.right() - tx, rect.h()), 1, fg);
            } else if (showHint && hint != null) {
                Gfx.textLeft(c, hint, new UiRect(tx - 1, rect.y(), rect.right() - tx + 1, rect.h()), 1,
                        enabled ? sub : UiTheme.TEXT_DISABLED);
            }
        } else if (label != null) {
            Gfx.textCenter(c, label, labelPadRight <= 0 ? rect
                    : new UiRect(rect.x(), rect.y(), Math.max(0, rect.w() - labelPadRight), rect.h()), fg);
        }
    }
}
