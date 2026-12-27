package io.github.ch3225.fifteenkey.core.engrave;

/**
 * 谱面配色（ARGB）。
 *
 * @param ink           符号（符头、符干、谱号、小节线……）
 * @param staffLine     谱线、加线
 * @param selected      选中的符头（及其变音记号、附点）
 * @param ghost         预览音符与辅助竖线（应带透明度）
 * @param playhead      播放线
 * @param measureNumber 小节号
 */
public record EngraveTheme(int ink, int staffLine, int selected, int ghost, int playhead, int measureNumber) {
    /** 浅色纸面上的深色符号。 */
    public static EngraveTheme light() {
        return new EngraveTheme(0xFF1C1B19, 0xFF4F4B45, 0xFF2368D8, 0x88305A9A, 0xCCE0482C, 0xFF77726A);
    }
}
