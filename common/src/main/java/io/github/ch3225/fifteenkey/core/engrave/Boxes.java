package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.notate.Clef;
import io.github.ch3225.fifteenkey.core.notate.Element;
import io.github.ch3225.fifteenkey.core.notate.Head;
import io.github.ch3225.fifteenkey.core.notate.NotatedMeasure;

import java.util.ArrayList;
import java.util.List;

/**
 * 排版结果的内部数据结构（包内可见）。
 * 约定：x 为排版坐标（GUI 像素）；元素内部的 dx 相对元素的列 x（正常位置符头的左缘）；
 * y 为相对所在谱表最上线的局部坐标（向下为正），画图/查询时再加上该行谱表的 staffTop。
 */
final class Boxes {
    private Boxes() {
    }

    /** 一个符头。 */
    static final class HeadBox {
        final Head head;
        final HeadKey key;
        final Glyph glyph;
        final int pos;
        final float y;
        float dx;
        /** 附点（dx, y），可为空。 */
        float[] dots = new float[0];
        /** 变音记号（没有为 null）。 */
        Glyph acc;
        float accDx;

        HeadBox(Head head, HeadKey key, Glyph glyph, float y) {
            this.head = head;
            this.key = key;
            this.glyph = glyph;
            this.pos = head.staffPosition();
            this.y = y;
        }
    }

    /** 一个元素（音符/和弦或休止）。 */
    static final class ElemBox {
        final Element e;
        final int staff;
        final int voiceIndex;
        /** 该谱表内第几条旋律线（按出现顺序，含补出的 -1 旋律线）。 */
        final int voiceSlot;
        final int eventTick;
        int col;
        float x;
        boolean stemUp;
        int type;

        // 休止
        Glyph restGlyph;
        float restDx;
        float restY;
        float[] restDots = new float[0];

        // 音符
        HeadBox[] heads = new HeadBox[0];
        /** 加线：(y, dx0, dx1) 三元组。 */
        float[] ledgers = new float[0];
        boolean hasStem;
        /** 符干左缘 dx、符头端 y0、末端 y1。 */
        float stemDx;
        float stemY0;
        float stemY1;
        Glyph flag;
        float flagDx;
        float flagY;
        int beams;
        boolean beamed;

        float leftExt;
        float rightExt;
        float yMin;
        float yMax;

        ElemBox(Element e, int staff, int voiceIndex, int voiceSlot, int eventTick) {
            this.e = e;
            this.staff = staff;
            this.voiceIndex = voiceIndex;
            this.voiceSlot = voiceSlot;
            this.eventTick = eventTick;
        }

        boolean isRest() {
            return e.isRest();
        }

        /** 符干的绝对 x（左缘）。 */
        float stemX() {
            return x + stemDx;
        }
    }

    /** 一道符杠（或符杠的一段）：上缘从 (x0, y0) 到 (x1, y1)，厚 t。y 为局部坐标。 */
    record Beam(int staff, float x0, float y0, float x1, float y1, float t) {
    }

    /**
     * 连音数字：数字串的水平中心 cx，基线 y（局部）。
     *
     * @param hook 括号两端的小钩朝哪（1 = 向下，-1 = 向上，都指向音符）；0 = 不画括号（整组连在一道符杠上，看得出是一组）
     * @param x0   括号左端；x1 右端
     */
    record TupletMark(int staff, int number, float cx, float baseline, int hook, float x0, float x1) {
    }

    /** 一段延音线：端点 x0/x1、端点 y（局部），dir = -1 向上弯，+1 向下弯。 */
    record TieSeg(int staff, float x0, float x1, float y, int dir) {
    }

    /** 一个小节。 */
    static final class MeasBox {
        final NotatedMeasure m;
        final List<ElemBox> elems = new ArrayList<>();
        int[] colTicks;
        float[] colLeft;
        float[] colRight;
        float[] segMin;
        float[] segIdeal;
        float leadIn;
        /** 最后一小节为终止线多留的宽度。 */
        float endExtra;
        /** 行中（非行首）的调号/拍号宽度。 */
        float prefixW;
        boolean prefixKey;
        boolean prefixTime;

        int system;
        float xStart;
        float contentX;
        float xEnd;
        float[] colX;

        MeasBox(NotatedMeasure m) {
            this.m = m;
        }

        float segWidth(int i, float k) {
            return Math.max(segMin[i], segIdeal[i] * k);
        }

        /** 不含行首记号、行中记号的宽度（按伸缩系数 k）。 */
        float bodyWidth(float k) {
            float w = leadIn + endExtra;
            for (int i = 0; i < segMin.length; i++) w += segWidth(i, k);
            return w;
        }
    }

    /** 一行（system）。 */
    static final class SysBox {
        final int index;
        int first;
        int last;
        float top;
        float bottom;
        float[] staffTop;
        float x0;
        float x1;
        boolean justified;
        // 行首记号
        Clef[] clefs;
        int fifths;
        boolean showTime;
        int num;
        int den;
        float clefX;
        float keyX;
        float timeX;
        float headerEnd;
        float above;
        float below;
        final List<Beam> beams = new ArrayList<>();
        final List<TupletMark> tuplets = new ArrayList<>();
        final List<TieSeg> ties = new ArrayList<>();

        SysBox(int index) {
            this.index = index;
        }
    }
}
