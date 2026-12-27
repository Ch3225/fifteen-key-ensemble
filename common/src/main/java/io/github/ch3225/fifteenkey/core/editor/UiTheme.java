package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.engrave.EngraveTheme;

/** 编辑器界面的配色与固定尺寸（深色扁平面板 + 浅色谱纸）。 */
final class UiTheme {
    /** 面板底色（半透明，盖在游戏画面上）。 */
    static final int PANEL = 0xEB1E1F24;
    /** 面板内再深一层的底色（列表、输入框）。 */
    static final int WELL = 0xFF16171B;
    static final int TEXT = 0xFFFFFFFF;
    static final int TEXT_SECONDARY = 0xFFA8ADB8;
    static final int TEXT_DISABLED = 0xFF5E626C;
    /** 选中状态。 */
    static final int ACCENT = 0xFF4DA3FF;
    static final int PAPER = 0xFFF6F3EA;
    static final int ERROR = 0xFFFF6B6B;
    static final int WARN = 0xFFFFC266;
    static final int OK = 0xFF7FD48A;
    static final int BUTTON = 0xFF2B2D34;
    static final int BUTTON_HOVER = 0xFF3A3D47;
    static final int ROW_HOVER = 0xFF2A2C33;
    static final int ROW_SELECTED = 0xFF233A57;
    static final int SEPARATOR = 0xFF34363E;
    static final int TOOLTIP_BG = 0xF0101114;
    /** 下拉列表的底色（不透明，免得下面的控件透出来）。 */
    static final int POPUP_BG = 0xFF131418;
    static final int SCROLLBAR = 0xFF4A4D57;
    static final int SCROLLBAR_PAPER = 0x55303030;

    /** 播放位置标记（谱面上的竖线与小三角；与红色的移动播放线区分）。 */
    static final int MARKER = 0xFF0E9F6E;
    /** 播放位置在深色底栏上的文字颜色。 */
    static final int MARKER_TEXT = 0xFF63D6A8;
    /** 框选矩形的填充与边框。 */
    static final int SELECT_BOX_FILL = 0x332368D8;
    static final int SELECT_BOX_EDGE = 0xCC2368D8;
    /** 插入模式"刚放下的音"（↑↓ 调的那个）符头底下的淡色衬底与边框（琥珀色，与选中的蓝色区分）。 */
    static final int LAST_PLACED_FILL = 0x40F0A020;
    static final int LAST_PLACED_EDGE = 0xA0D08000;

    /** 谱面配色。 */
    static final EngraveTheme PAPER_THEME = EngraveTheme.light();

    private UiTheme() {
    }

    /** 让文字（Minecraft 字体大写字母高 7）在高 h 的框里垂直居中时的 y 偏移。 */
    static int textDy(int h) {
        return Math.max(0, (h - 7) / 2);
    }
}
