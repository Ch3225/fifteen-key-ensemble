package io.github.ch3225.fifteenkey.core.engrave;

import java.util.Set;

/**
 * 绘制时的可变状态（与排版无关，每帧可以不同）。
 *
 * @param theme                  配色
 * @param selected               选中的符头（null 视为空）
 * @param ghostOrNull            预览音符，null = 不画
 * @param playheadTickOrNegative 播放线所在 tick，负数 = 不画
 */
public record RenderState(EngraveTheme theme, Set<HeadKey> selected, Ghost ghostOrNull, float playheadTickOrNegative) {
    public RenderState {
        selected = selected == null ? Set.of() : selected;
    }

    /** 只有配色、没有选中/预览/播放线。 */
    public static RenderState plain(EngraveTheme theme) {
        return new RenderState(theme, Set.of(), null, -1f);
    }
}
