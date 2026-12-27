package io.github.ch3225.fifteenkey.core.sheet;

import java.util.List;

/**
 * 一张 Music Maker 乐谱。注意：原始数据没有拍号、小节线和拍子单位，slot 只是网格。
 *
 * @param notes             音符列表（顺序即 sourceIndex）
 * @param bps               每秒格数（1..50），记谱不使用
 * @param highlightInterval 编辑器高亮间隔 hl；12 视为“未设置”
 */
public record SheetData(List<SheetNote> notes, int bps, int highlightInterval) {
    /** Music Maker 的默认高亮间隔，视为未设置。 */
    public static final int DEFAULT_HIGHLIGHT = 12;

    public SheetData {
        notes = List.copyOf(notes);
    }

    /** hl 是否被用户改过（不是默认值 12 且为正）。 */
    public boolean hasCustomHighlight() {
        return highlightInterval > 0 && highlightInterval != DEFAULT_HIGHLIGHT;
    }
}
