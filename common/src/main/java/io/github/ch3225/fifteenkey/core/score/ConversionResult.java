package io.github.ch3225.fifteenkey.core.score;

import java.util.List;
import java.util.Objects;

/**
 * 原版乐谱 → 新乐谱的结果。
 *
 * @param score    转换出的乐谱
 * @param warnings 提示（英文诊断文本：速度取整、位置量化、音被截短等）；空表示无损
 */
public record ConversionResult(Score score, List<String> warnings) {
    public ConversionResult {
        Objects.requireNonNull(score, "score");
        warnings = List.copyOf(warnings);
    }
}
