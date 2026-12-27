package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.sheet.SheetData;

import java.util.List;
import java.util.Objects;

/**
 * 新乐谱的一个声部 → 原版乐谱的结果。
 *
 * @param sheet          原版乐谱数据（音符按 (格, 音高) 排序；pitch 为 Music Maker 音高编号）
 * @param prevInstrument 原版乐谱记录的乐器（取声部默认乐器）
 * @param title          标题（声部名，空则用乐谱标题）
 * @param warnings       无法表示而丢失/近似的信息（英文诊断文本）；空表示无损
 */
public record LegacyExport(SheetData sheet, int prevInstrument, String title, List<String> warnings) {
    public LegacyExport {
        Objects.requireNonNull(sheet, "sheet");
        title = title == null ? "" : title;
        warnings = List.copyOf(warnings);
    }
}
