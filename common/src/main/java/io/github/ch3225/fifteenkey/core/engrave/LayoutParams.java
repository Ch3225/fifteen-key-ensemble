package io.github.ch3225.fifteenkey.core.engrave;

/**
 * 排版参数（单位：GUI 像素）。
 *
 * @param pageWidth     纸面内容区宽度
 * @param staffSpace    谱线间距（staff space）
 * @param marginX       左右页边距（谱表从 marginX 画到 pageWidth − marginX；大括号画在左边距里）
 * @param marginTop     上边距（下边距同值）
 * @param systemGap     相邻两行（system）内容之间的最小空白
 * @param grandStaffGap 大谱表上行最下线到下行最上线的距离
 */
public record LayoutParams(float pageWidth, float staffSpace, float marginX, float marginTop, float systemGap,
                           float grandStaffGap) {
    /** 默认参数：staff space = 5 GUI 像素。 */
    public static LayoutParams defaults(float pageWidth) {
        float s = 5f;
        return new LayoutParams(pageWidth, s, 2.4f * s, 1.6f * s, 1.6f * s, 7f * s);
    }
}
