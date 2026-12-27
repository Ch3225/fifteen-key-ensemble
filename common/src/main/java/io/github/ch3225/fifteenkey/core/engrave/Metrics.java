package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.notate.Clef;
import io.github.ch3225.fifteenkey.core.score.Score;

/** 排版常量与小工具。长度单位：staff space（下文记作 S），用时乘以 staffSpace。 */
final class Metrics {
    private Metrics() {
    }

    static final float STAFF_LINE = 0.13f;
    static final float LEDGER = 0.16f;
    /** 加线比符头左右各多出的长度。 */
    static final float LEDGER_EXT = 0.33f;
    static final float STEM = 0.12f;
    static final float STEM_LEN = 3.5f;
    static final float BEAM = 0.5f;
    /** 相邻两道符杠的间距（中心距 = BEAM + BEAM_GAP）。 */
    static final float BEAM_GAP = 0.25f;
    static final float BAR_THIN = 0.16f;
    static final float BAR_THICK = 0.5f;
    static final float BAR_FINAL_GAP = 0.4f;
    /** 符头右缘到第一个附点的距离、附点之间的步长。 */
    static final float DOT_GAP = 0.4f;
    static final float DOT_STEP = 0.55f;
    /** 变音记号与符头、记号列之间的间隙。 */
    static final float ACC_GAP = 0.22f;
    static final float ACC_COL_GAP = 0.12f;
    /** 小节内容起点（小节线或行首记号之后）到第一列的固定距离。 */
    static final float LEAD_IN = 1.1f;
    /** 两列之间至少空出的距离（在左右伸出量之外）。 */
    static final float COL_PAD = 0.45f;
    /** 最后一列到小节线至少空出的距离。 */
    static final float END_PAD = 1.0f;
    /** 行首记号的间距。 */
    static final float CLEF_LEFT = 0.5f;
    static final float SIG_GAP = 0.7f;
    /** 一行谱表上下至少留出的空间（4 S ≈ 小节号 + 3 条加线）。 */
    static final float MIN_REACH = 4f;
    /** 命中测试：谱表上下可及的范围。 */
    static final float HIT_REACH = 6f;
    /** 命中测试：符头外扩的容差。 */
    static final float HEAD_TOL = 0.3f;
    /**
     * 小节号所占高度（GUI 像素）：文字一律按原大画（缩放 1，字体高 8）。
     * 不用小于 1 的缩放：游戏里强制 Unicode 字体时，GUI 2 下缩小的中文/数字会丢笔画。
     */
    static final float NUMBER_H = 8f;
    /**
     * 小节号底边在本行最上一条谱线之上的距离（S）：比高音谱号顶端（谱号原点在第二线，即最上线下方 3 S）再高 0.4 S，至少 1 S。
     * 小节号画在行首、与谱号横向重叠，原大文字（8 GUI 像素高）放在 1 S 处会压到谱号顶端。
     */
    static final float NUMBER_LIFT = Math.max(1.0f, Glyph.G_CLEF.top() - 3f + 0.4f);

    /** 时长对应的理想间距（S）：四分音符 3.6，二分 4.8，全音符 6.7，八分 2.8，十六分 2.2。 */
    static float spaceFor(int ticks) {
        double q = Math.max(ticks, 1) / (double) Score.PPQ;
        return (float) (1.2 + 2.4 * Math.pow(q, 0.6));
    }

    /** 谱表位置 → 相对本行谱表最上线的 y（S 单位乘 staffSpace 之前）。 */
    static float posY(int pos, float s) {
        return (8 - pos) * s / 2f;
    }

    static Glyph headGlyph(int type) {
        return type <= 0 ? Glyph.NOTEHEAD_WHOLE : type == 1 ? Glyph.NOTEHEAD_HALF : Glyph.NOTEHEAD_BLACK;
    }

    static Glyph restGlyph(int type) {
        return switch (Math.max(0, Math.min(6, type))) {
            case 0 -> Glyph.REST_WHOLE;
            case 1 -> Glyph.REST_HALF;
            case 2 -> Glyph.REST_QUARTER;
            case 3 -> Glyph.REST_8TH;
            case 4 -> Glyph.REST_16TH;
            case 5 -> Glyph.REST_32ND;
            default -> Glyph.REST_64TH;
        };
    }

    /** 休止符原点所在的谱表位置：全休止挂在第四线下，其余以中间线为原点。 */
    static int restPos(int type) {
        return type <= 0 ? 6 : 4;
    }

    static Glyph flagGlyph(int type, boolean up) {
        return switch (type) {
            case 3 -> up ? Glyph.FLAG_8TH_UP : Glyph.FLAG_8TH_DOWN;
            case 4 -> up ? Glyph.FLAG_16TH_UP : Glyph.FLAG_16TH_DOWN;
            case 5 -> up ? Glyph.FLAG_32ND_UP : Glyph.FLAG_32ND_DOWN;
            default -> up ? Glyph.FLAG_64TH_UP : Glyph.FLAG_64TH_DOWN;
        };
    }

    /** 带旗音符的符干加长量（S）：32 分 +0.5，64 分 +1.25。 */
    static float flagExtra(int type) {
        return type == 5 ? 0.5f : type >= 6 ? 1.25f : 0f;
    }

    static Glyph accGlyph(Accidental a) {
        return switch (a) {
            case SHARP -> Glyph.ACCIDENTAL_SHARP;
            case FLAT -> Glyph.ACCIDENTAL_FLAT;
            case NATURAL -> Glyph.ACCIDENTAL_NATURAL;
            case DOUBLE_SHARP -> Glyph.ACCIDENTAL_DOUBLE_SHARP;
            case DOUBLE_FLAT -> Glyph.ACCIDENTAL_DOUBLE_FLAT;
            default -> null;
        };
    }

    static float width(Glyph g) {
        return g.right() - g.left();
    }

    private static final int[] SHARP_POS = {8, 5, 9, 6, 3, 7, 4};
    private static final int[] FLAT_POS = {4, 7, 3, 6, 2, 5, 1};

    /** 调号第 i 个记号的谱表位置（高音谱表的位置，低音谱表低两格）。 */
    static int keyPos(Clef clef, boolean sharp, int i) {
        int p = sharp ? SHARP_POS[i] : FLAT_POS[i];
        return clef == Clef.BASS ? p - 2 : p;
    }

    static float keyStep(boolean sharp) {
        return sharp ? 1.0f : 0.92f;
    }

    /** 调号总宽（S），C 大调为 0。 */
    static float keyWidth(int fifths) {
        int n = Math.abs(fifths);
        if (n == 0) return 0;
        boolean sharp = fifths > 0;
        Glyph g = sharp ? Glyph.ACCIDENTAL_SHARP : Glyph.ACCIDENTAL_FLAT;
        return (n - 1) * keyStep(sharp) + width(g);
    }

    static Glyph timeDigit(int d) {
        return Glyph.valueOf("TIME_SIG_" + d);
    }

    static Glyph tupletDigit(int d) {
        return Glyph.valueOf("TUPLET_" + d);
    }

    /** 一个数字串（拍号用字形）的宽度（S）。 */
    static float digitsWidth(int value) {
        float w = 0;
        for (char ch : Integer.toString(value).toCharArray()) w += timeDigit(ch - '0').advance();
        return w;
    }

    static float timeWidth(int num, int den) {
        return Math.max(digitsWidth(num), digitsWidth(den));
    }

    static float clefWidth(Clef clef) {
        return clef == Clef.BASS ? Glyph.F_CLEF.right() : Glyph.G_CLEF.right();
    }

    /** 谱号原点所在的谱表位置：G 谱号在第二线（G4），F 谱号在第四线（F3）。 */
    static int clefPos(Clef clef) {
        return clef == Clef.BASS ? 6 : 2;
    }
}
