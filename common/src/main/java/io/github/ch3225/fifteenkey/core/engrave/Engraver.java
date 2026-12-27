package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.engrave.Boxes.Beam;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.ElemBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.HeadBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.MeasBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.SysBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.TieSeg;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.TupletMark;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.notate.Clef;
import io.github.ch3225.fifteenkey.core.notate.Element;
import io.github.ch3225.fifteenkey.core.notate.Head;
import io.github.ch3225.fifteenkey.core.notate.NotatedMeasure;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.notate.NotatedStaff;
import io.github.ch3225.fifteenkey.core.notate.NotatedVoice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static io.github.ch3225.fifteenkey.core.engrave.Metrics.*;

/**
 * 排版：{@link NotatedPart}（记谱层已做完全部音乐上的决定）→ 带坐标的 {@link PageLayout}。
 *
 * <p>步骤：① 每个元素算出相对自身列的形状（符头错位、变音记号分列、加线、附点、符干、符尾）与左右伸出量；
 * ② 每小节把所有谱表/旋律线的起点 tick 合成"列"，相邻两列之间是一根"弹簧"：理想宽度按时长
 * （{@link Metrics#spaceFor}），最小宽度 = 左列右伸出 + 右列左伸出 + 间隙；
 * ③ 贪心换行（弹簧压到 0.85 倍还放得下就放进本行）；④ 每行求伸缩系数 k 使宽度正好等于行宽
 * （每根弹簧宽 = max(最小, 理想 × k)，二分求解），最后一行自然宽度不到行宽 75% 时不拉伸；
 * ⑤ 符杠、连音数字；⑥ 延音线（跨行时两边各画半段）；⑦ 按各行内容的上下伸出量纵向堆叠。</p>
 */
public final class Engraver {
    private Engraver() {
    }

    /** 排版一个声部（一行或两行谱表）。 */
    public static PageLayout layout(NotatedPart part, LayoutParams params) {
        float s = params.staffSpace();
        int staffCount = part.staffType().staffCount();
        List<NotatedMeasure> ms = part.measures();
        int n = ms.size();
        Map<Long, Integer> evTick = eventTicks(part);
        MeasBox[] mb = new MeasBox[n];
        for (int i = 0; i < n; i++) {
            mb[i] = buildMeasure(ms.get(i), s, evTick, i == n - 1);
        }
        List<SysBox> systems = breakSystems(mb, params, staffCount);
        for (SysBox sys : systems) {
            placeSystem(sys, mb, params, sys.index == systems.size() - 1);
            finishSystem(sys, mb, s);
        }
        ties(mb, systems, s);
        stack(systems, mb, params, staffCount);
        return new PageLayout(part, params, mb, systems.toArray(new SysBox[0]), staffCount);
    }

    // ------------------------------------------------------------------ 事件起点

    static long key(int a, int b) {
        return ((long) a << 32) | (b & 0xFFFFFFFFL);
    }

    /** (旋律线, 源事件) → 该事件第一片的 tick（= 事件起点）。 */
    private static Map<Long, Integer> eventTicks(NotatedPart part) {
        Map<Long, Integer> out = new HashMap<>();
        for (NotatedMeasure m : part.measures()) {
            for (NotatedStaff st : m.staves()) {
                for (NotatedVoice v : st.voices()) {
                    if (v.voiceIndex() < 0) continue;
                    for (Element e : v.elements()) {
                        if (e.sourceEvent() < 0) continue;
                        out.merge(key(v.voiceIndex(), e.sourceEvent()), e.tick(), Math::min);
                    }
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ ① 元素形状

    private static MeasBox buildMeasure(NotatedMeasure m, float s, Map<Long, Integer> evTick, boolean last) {
        MeasBox b = new MeasBox(m);
        for (NotatedStaff st : m.staves()) {
            int real = 0;
            for (NotatedVoice v : st.voices()) if (v.voiceIndex() >= 0) real++;
            int slot = 0;
            for (NotatedVoice v : st.voices()) {
                int vs = slot++;
                int restShift = real > 1 && v.voiceIndex() >= 0 ? (vs == 0 ? 4 : -4) : 0;
                for (Element e : v.elements()) {
                    int et = e.tick();
                    if (v.voiceIndex() >= 0 && e.sourceEvent() >= 0) {
                        et = evTick.getOrDefault(key(v.voiceIndex(), e.sourceEvent()), e.tick());
                    }
                    ElemBox eb = new ElemBox(e, st.staff(), v.voiceIndex(), vs, et);
                    shape(eb, s, restShift);
                    b.elems.add(eb);
                }
            }
        }
        // 列
        TreeSet<Integer> ticks = new TreeSet<>();
        ticks.add(m.startTick());
        for (ElemBox eb : b.elems) {
            int t = eb.e.tick();
            if (t >= m.startTick() && t < m.endTick()) ticks.add(t);
        }
        int nc = ticks.size();
        b.colTicks = new int[nc];
        int ci = 0;
        for (int t : ticks) b.colTicks[ci++] = t;
        b.colLeft = new float[nc];
        b.colRight = new float[nc];
        for (ElemBox eb : b.elems) {
            int c = Arrays.binarySearch(b.colTicks, eb.e.tick());
            if (c < 0) c = Math.max(0, -c - 2);
            eb.col = c;
            if (eb.e.wholeBarRest()) continue;
            b.colLeft[c] = Math.max(b.colLeft[c], eb.leftExt);
            b.colRight[c] = Math.max(b.colRight[c], eb.rightExt);
        }
        b.segMin = new float[nc];
        b.segIdeal = new float[nc];
        for (int c = 0; c < nc; c++) {
            int next = c + 1 < nc ? b.colTicks[c + 1] : m.endTick();
            b.segIdeal[c] = spaceFor(next - b.colTicks[c]) * s;
            b.segMin[c] = b.colRight[c] + (c + 1 < nc ? b.colLeft[c + 1] + COL_PAD * s : END_PAD * s);
        }
        b.leadIn = LEAD_IN * s + b.colLeft[0];
        b.endExtra = last ? (BAR_THICK + BAR_FINAL_GAP + BAR_THIN) * s : 0f;
        b.prefixKey = m.index() > 0 && m.showKeySig() && m.fifths() != 0;
        b.prefixTime = m.index() > 0 && m.showTimeSig();
        float pw = 0;
        if (b.prefixKey) pw += SIG_GAP * s + keyWidth(m.fifths()) * s;
        if (b.prefixTime) pw += SIG_GAP * s + timeWidth(m.num(), m.den()) * s;
        b.prefixW = pw;
        return b;
    }

    private static void shape(ElemBox eb, float s, int restShift) {
        Element e = eb.e;
        int type = e.value() == null ? 2 : Math.max(0, Math.min(6, e.value().type()));
        int dots = e.value() == null ? 0 : e.value().dots();
        eb.type = type;
        eb.stemUp = e.stemUp();
        float headW = Glyph.NOTEHEAD_BLACK.right() * s;
        if (e.isRest()) {
            Glyph g = e.wholeBarRest() ? Glyph.REST_WHOLE : restGlyph(type);
            int pos = (e.wholeBarRest() ? 6 : restPos(type)) + restShift;
            if (e.wholeBarRest()) dots = 0;
            eb.restGlyph = g;
            eb.restY = posY(pos, s);
            float w = width(g) * s;
            eb.restDx = (headW - w) / 2f - g.left() * s;
            float right = eb.restDx + g.right() * s;
            eb.restDots = new float[dots * 2];
            int dotPos = (type <= 1 ? pos - 1 : 5 + restShift);
            for (int i = 0; i < dots; i++) {
                eb.restDots[i * 2] = right + (DOT_GAP + i * DOT_STEP) * s;
                eb.restDots[i * 2 + 1] = posY(dotPos, s);
            }
            eb.leftExt = Math.max(0, -(eb.restDx + g.left() * s));
            eb.rightExt = dots > 0 ? eb.restDots[(dots - 1) * 2] + width(Glyph.AUGMENTATION_DOT) * s : right;
            eb.yMin = eb.restY - g.top() * s;
            eb.yMax = eb.restY - g.bottom() * s;
            return;
        }
        Glyph hg = headGlyph(type);
        float hw = hg.right() * s;
        List<Head> hs = e.heads();
        int n = hs.size();
        HeadBox[] heads = new HeadBox[n];
        for (int i = 0; i < n; i++) {
            Head h = hs.get(i);
            heads[i] = new HeadBox(h, new HeadKey(eb.voiceIndex, eb.eventTick, h.midi()), hg,
                    posY(h.staffPosition(), s));
        }
        Arrays.sort(heads, (a, b) -> Integer.compare(a.pos, b.pos));
        eb.heads = heads;
        if (n == 0) {
            eb.yMin = eb.yMax = posY(4, s);
            return;
        }
        // 二度错位：符干朝上时上面的音放到右侧，朝下时下面的音放到左侧（全音符按朝上处理）
        boolean up = type == 0 || eb.stemUp;
        float shift = type == 0 ? hw : hw - STEM * s;
        boolean prev = false;
        if (up) {
            for (int i = 1; i < n; i++) {
                if (heads[i].pos - heads[i - 1].pos <= 1 && !prev) {
                    heads[i].dx = shift;
                    prev = true;
                } else {
                    prev = false;
                }
            }
        } else {
            for (int i = n - 2; i >= 0; i--) {
                if (heads[i + 1].pos - heads[i].pos <= 1 && !prev) {
                    heads[i].dx = -shift;
                    prev = true;
                } else {
                    prev = false;
                }
            }
        }
        int minPos = heads[0].pos, maxPos = heads[n - 1].pos;
        float minDx = 0, maxRight = hw;
        for (HeadBox h : heads) {
            minDx = Math.min(minDx, h.dx);
            maxRight = Math.max(maxRight, h.dx + hw);
        }
        float left = minDx, right = maxRight;
        float yMin = posY(maxPos, s) - 0.5f * s, yMax = posY(minPos, s) + 0.5f * s;

        // 加线
        List<Float> led = new ArrayList<>();
        for (int l = -2; l >= minPos; l -= 2) addLedger(led, heads, l, true, hw, s);
        for (int l = 10; l <= maxPos; l += 2) addLedger(led, heads, l, false, hw, s);
        eb.ledgers = new float[led.size()];
        for (int i = 0; i < led.size(); i++) eb.ledgers[i] = led.get(i);
        for (int i = 0; i < eb.ledgers.length; i += 3) {
            left = Math.min(left, eb.ledgers[i + 1]);
            right = Math.max(right, eb.ledgers[i + 2]);
        }

        // 变音记号：从上到下，放进第一个不与已有记号纵向重叠的列
        List<HeadBox> withAcc = new ArrayList<>();
        for (int i = n - 1; i >= 0; i--) {
            Accidental a = heads[i].head.shown();
            if (a != null && a != Accidental.NONE) withAcc.add(heads[i]);
        }
        if (!withAcc.isEmpty()) {
            List<List<float[]>> cols = new ArrayList<>();
            List<Float> colW = new ArrayList<>();
            int[] colOf = new int[withAcc.size()];
            float pad = 0.08f * s;
            for (int k = 0; k < withAcc.size(); k++) {
                HeadBox h = withAcc.get(k);
                Glyph g = accGlyph(h.head.shown());
                h.acc = g;
                float top = h.y - g.top() * s, bot = h.y - g.bottom() * s;
                int c = 0;
                for (; c < cols.size(); c++) {
                    boolean clash = false;
                    for (float[] iv : cols.get(c)) {
                        if (top < iv[1] + pad && bot > iv[0] - pad) {
                            clash = true;
                            break;
                        }
                    }
                    if (!clash) break;
                }
                if (c == cols.size()) {
                    cols.add(new ArrayList<>());
                    colW.add(0f);
                }
                cols.get(c).add(new float[]{top, bot});
                colW.set(c, Math.max(colW.get(c), width(g) * s));
                colOf[k] = c;
                yMin = Math.min(yMin, top);
                yMax = Math.max(yMax, bot);
            }
            float[] edge = new float[cols.size()];
            // 带加线的音：记号让开加线
            boolean ledgered = false;
            for (HeadBox h : withAcc) ledgered |= h.pos <= -2 || h.pos >= 10;
            edge[0] = minDx - (ledgered ? LEDGER_EXT + 0.12f : ACC_GAP) * s;
            for (int c = 1; c < edge.length; c++) edge[c] = edge[c - 1] - colW.get(c - 1) - ACC_COL_GAP * s;
            for (int k = 0; k < withAcc.size(); k++) {
                HeadBox h = withAcc.get(k);
                h.accDx = edge[colOf[k]] - h.acc.right() * s;
                left = Math.min(left, h.accDx + h.acc.left() * s);
            }
        }

        // 附点：线上的音点在上方的间里；已被占用则放下方的间
        if (dots > 0) {
            Set<Integer> used = new HashSet<>();
            float dotX = maxRight + DOT_GAP * s;
            for (int i = n - 1; i >= 0; i--) {
                HeadBox h = heads[i];
                boolean line = Math.floorMod(h.pos, 2) == 0;
                int p = line ? h.pos + 1 : h.pos;
                if (used.contains(p)) {
                    if (!line) continue;
                    p = h.pos - 1;
                    if (used.contains(p)) continue;
                }
                used.add(p);
                h.dots = new float[dots * 2];
                for (int d = 0; d < dots; d++) {
                    h.dots[d * 2] = dotX + d * DOT_STEP * s;
                    h.dots[d * 2 + 1] = posY(p, s);
                }
            }
            right = Math.max(right, dotX + (dots - 1) * DOT_STEP * s + width(Glyph.AUGMENTATION_DOT) * s);
        }

        // 符干与符尾（连杠的符干末端在 finishSystem 里重算）
        eb.hasStem = type >= 1;
        eb.beams = Math.max(0, type - 2);
        eb.beamed = e.beamGroup() >= 0 && type >= 3;
        if (eb.hasStem) {
            float len = (STEM_LEN + flagExtra(type)) * s;
            float mid = posY(4, s);
            if (eb.stemUp) {
                eb.stemDx = hg.stemUpSEx() * s - STEM * s;
                eb.stemY0 = posY(minPos, s) - hg.stemUpSEy() * s;
                eb.stemY1 = Math.min(posY(maxPos, s) - len, mid);
            } else {
                eb.stemDx = hg.stemDownNWx() * s;
                eb.stemY0 = posY(maxPos, s) - hg.stemDownNWy() * s;
                eb.stemY1 = Math.max(posY(minPos, s) + len, mid);
            }
            if (type >= 3 && !eb.beamed) setFlag(eb, s);
            yMin = Math.min(yMin, Math.min(eb.stemY0, eb.stemY1));
            yMax = Math.max(yMax, Math.max(eb.stemY0, eb.stemY1));
            if (eb.flag != null) {
                right = Math.max(right, eb.flagDx + eb.flag.right() * s);
                yMin = Math.min(yMin, eb.flagY - eb.flag.top() * s);
                yMax = Math.max(yMax, eb.flagY - eb.flag.bottom() * s);
            }
        }
        eb.leftExt = Math.max(0, -left);
        eb.rightExt = right;
        eb.yMin = yMin;
        eb.yMax = yMax;
    }

    private static void setFlag(ElemBox eb, float s) {
        Glyph f = flagGlyph(eb.type, eb.stemUp);
        eb.flag = f;
        eb.flagDx = eb.stemDx - f.attachX() * s;
        eb.flagY = eb.stemY1 + f.attachY() * s;
    }

    private static void addLedger(List<Float> out, HeadBox[] heads, int line, boolean below, float hw, float s) {
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE;
        for (HeadBox h : heads) {
            if (below ? h.pos <= line : h.pos >= line) {
                x0 = Math.min(x0, h.dx);
                x1 = Math.max(x1, h.dx + hw);
            }
        }
        if (x0 > x1) return;
        out.add(posY(line, s));
        out.add(x0 - LEDGER_EXT * s);
        out.add(x1 + LEDGER_EXT * s);
    }

    // ------------------------------------------------------------------ ③ 换行

    private static List<SysBox> breakSystems(MeasBox[] mb, LayoutParams p, int staffCount) {
        float avail = p.pageWidth() - 2 * p.marginX();
        List<SysBox> out = new ArrayList<>();
        int i = 0;
        while (i < mb.length) {
            SysBox sys = new SysBox(out.size());
            sys.first = i;
            header(sys, mb[i], p, staffCount);
            float used = (sys.headerEnd - sys.x0) + tieLead(mb[i], p.staffSpace()) + mb[i].bodyWidth(0.85f);
            int j = i + 1;
            while (j < mb.length) {
                float w = mb[j].prefixW + mb[j].bodyWidth(0.85f);
                if (used + w > avail) break;
                used += w;
                j++;
            }
            sys.last = j - 1;
            out.add(sys);
            i = j;
        }
        return out;
    }

    /** 行首小节的第一列有延音线连过来时，多留出的距离（给行首的半段延音线）。 */
    private static float tieLead(MeasBox b, float s) {
        for (ElemBox eb : b.elems) {
            if (eb.col != 0) continue;
            for (HeadBox h : eb.heads) if (h.head.tieFromPrev()) return 1.6f * s;
        }
        return 0f;
    }

    /** 行首记号：谱号、调号、（需要时）拍号。 */
    private static void header(SysBox sys, MeasBox first, LayoutParams p, int staffCount) {
        float s = p.staffSpace();
        NotatedMeasure m = first.m;
        sys.x0 = p.marginX();
        sys.clefs = new Clef[staffCount];
        float clefW = 0;
        for (int k = 0; k < staffCount; k++) {
            sys.clefs[k] = k < m.staves().size() ? m.staves().get(k).clef() : Clef.TREBLE;
            clefW = Math.max(clefW, clefWidth(sys.clefs[k]) * s);
        }
        sys.fifths = m.fifths();
        sys.showTime = m.showTimeSig();
        sys.num = m.num();
        sys.den = m.den();
        sys.clefX = sys.x0 + CLEF_LEFT * s;
        float x = sys.clefX + clefW + SIG_GAP * s;
        sys.keyX = x;
        float kw = keyWidth(sys.fifths) * s;
        if (kw > 0) x += kw + SIG_GAP * s;
        sys.timeX = x;
        if (sys.showTime) x += timeWidth(sys.num, sys.den) * s + SIG_GAP * s;
        sys.headerEnd = x;
    }

    // ------------------------------------------------------------------ ④ 横向定位

    private static void placeSystem(SysBox sys, MeasBox[] mb, LayoutParams p, boolean lastSystem) {
        float avail = p.pageWidth() - 2 * p.marginX();
        float lead = tieLead(mb[sys.first], p.staffSpace());
        float fixed = sys.headerEnd - sys.x0 + lead;
        for (int j = sys.first; j <= sys.last; j++) {
            if (j > sys.first) fixed += mb[j].prefixW;
            fixed += mb[j].leadIn + mb[j].endExtra;
        }
        float target = avail - fixed;
        float natural = springs(mb, sys, 1f);
        boolean justify = !lastSystem || fixed + natural >= 0.75f * avail;
        float k = 1f;
        if (justify) {
            if (springs(mb, sys, 0f) >= target) {
                k = 0f;
            } else {
                float lo = 0f, hi = 1f;
                while (springs(mb, sys, hi) < target && hi < 1e4f) hi *= 2f;
                for (int it = 0; it < 50; it++) {
                    float mid = (lo + hi) / 2f;
                    if (springs(mb, sys, mid) < target) lo = mid;
                    else hi = mid;
                }
                k = (lo + hi) / 2f;
            }
        }
        sys.justified = justify;
        float x = sys.x0;
        for (int j = sys.first; j <= sys.last; j++) {
            MeasBox b = mb[j];
            b.system = sys.index;
            b.xStart = x;
            b.contentX = j == sys.first ? sys.headerEnd : x + b.prefixW;
            int nc = b.colTicks.length;
            b.colX = new float[nc];
            b.colX[0] = b.contentX + b.leadIn + (j == sys.first ? lead : 0f);
            for (int c = 0; c + 1 < nc; c++) b.colX[c + 1] = b.colX[c] + b.segWidth(c, k);
            b.xEnd = b.colX[nc - 1] + b.segWidth(nc - 1, k) + b.endExtra;
            x = b.xEnd;
        }
        if (justify && k > 0f) {
            // 消除二分误差：最后一条小节线正好落在行尾
            mb[sys.last].xEnd = sys.x0 + avail;
        }
        sys.x1 = mb[sys.last].xEnd;
        for (int j = sys.first; j <= sys.last; j++) {
            MeasBox b = mb[j];
            for (ElemBox eb : b.elems) {
                if (eb.e.wholeBarRest()) {
                    float s = p.staffSpace();
                    float center = (b.contentX + b.xEnd - b.endExtra) / 2f;
                    float w = width(eb.restGlyph) * s;
                    eb.x = center - w / 2f - eb.restDx - eb.restGlyph.left() * s;
                } else {
                    eb.x = b.colX[eb.col];
                }
            }
        }
    }

    private static float springs(MeasBox[] mb, SysBox sys, float k) {
        float w = 0;
        for (int j = sys.first; j <= sys.last; j++) {
            MeasBox b = mb[j];
            for (int c = 0; c < b.segMin.length; c++) w += b.segWidth(c, k);
        }
        return w;
    }

    // ------------------------------------------------------------------ ⑤ 符杠、连音

    private static void finishSystem(SysBox sys, MeasBox[] mb, float s) {
        for (int j = sys.first; j <= sys.last; j++) {
            MeasBox b = mb[j];
            Map<Long, List<ElemBox>> groups = new LinkedHashMap<>();
            Map<Long, List<ElemBox>> tuplets = new LinkedHashMap<>();
            for (ElemBox eb : b.elems) {
                if (eb.beamed && !eb.isRest()) {
                    groups.computeIfAbsent(key(eb.staff * 64 + eb.voiceSlot, eb.e.beamGroup()), q -> new ArrayList<>())
                            .add(eb);
                }
                if (eb.e.tuplet() != null) {
                    tuplets.computeIfAbsent(key(eb.staff * 64 + eb.voiceSlot, eb.e.tuplet().groupId()),
                            q -> new ArrayList<>()).add(eb);
                }
            }
            for (List<ElemBox> g : groups.values()) {
                if (g.size() < 2) {
                    for (ElemBox eb : g) {
                        eb.beamed = false;
                        setFlag(eb, s);
                    }
                } else {
                    beam(sys, g, s);
                }
            }
            for (List<ElemBox> g : tuplets.values()) tuplet(sys, g, s);
        }
    }

    private static void beam(SysBox sys, List<ElemBox> g, float s) {
        int n = g.size();
        boolean up = g.get(0).stemUp;
        float t = STEM * s;
        float[] sx = new float[n];
        float[] endY = new float[n];
        int[] endPos = new int[n];
        int maxBeams = 1;
        for (int i = 0; i < n; i++) {
            ElemBox eb = g.get(i);
            // 组内符干方向统一（记谱层已统一；这里保险起见按组首）
            if (eb.stemUp != up) {
                eb.stemUp = up;
                Glyph hg = eb.heads[0].glyph;
                if (up) {
                    eb.stemDx = hg.stemUpSEx() * s - t;
                    eb.stemY0 = eb.heads[0].y - hg.stemUpSEy() * s;
                } else {
                    eb.stemDx = hg.stemDownNWx() * s;
                    eb.stemY0 = eb.heads[eb.heads.length - 1].y - hg.stemDownNWy() * s;
                }
            }
            sx[i] = eb.stemX();
            HeadBox end = up ? eb.heads[eb.heads.length - 1] : eb.heads[0];
            endPos[i] = end.pos;
            endY[i] = end.y;
            maxBeams = Math.max(maxBeams, eb.beams);
        }
        float minLen = (STEM_LEN - 0.25f + 0.75f * Math.max(0, maxBeams - 2)) * s;
        int dpos = endPos[n - 1] - endPos[0];
        boolean concave = false;
        for (int i = 1; i < n - 1; i++) {
            if (up && endPos[i] > Math.max(endPos[0], endPos[n - 1])) concave = true;
            if (!up && endPos[i] < Math.min(endPos[0], endPos[n - 1])) concave = true;
        }
        float span = Math.max(sx[n - 1] - sx[0], 1e-3f);
        float slant = concave || dpos == 0 ? 0f : Math.min(Math.abs(dpos) * 0.25f, 1.0f) * s;
        slant = Math.min(slant, 0.25f * span);
        float slope = (dpos > 0 ? -1f : 1f) * slant / span;
        float mid = posY(4, s);
        float y0;
        if (up) {
            y0 = Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                float dx = sx[i] - sx[0];
                y0 = Math.min(y0, endY[i] - minLen - slope * dx);
                y0 = Math.min(y0, mid - slope * dx);
            }
        } else {
            y0 = -Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                float dx = sx[i] - sx[0];
                y0 = Math.max(y0, endY[i] + minLen - slope * dx);
                y0 = Math.max(y0, mid - slope * dx);
            }
        }
        for (int i = 0; i < n; i++) {
            ElemBox eb = g.get(i);
            eb.stemY1 = y0 + slope * (sx[i] - sx[0]);
            eb.yMin = Math.min(eb.yMin, eb.stemY1);
            eb.yMax = Math.max(eb.yMax, eb.stemY1);
        }
        int staff = g.get(0).staff;
        float bt = BEAM * s;
        float step = (BEAM + BEAM_GAP) * s;
        for (int level = 1; level <= maxBeams; level++) {
            float off = (level - 1) * step;
            int i = 0;
            while (i < n) {
                if (g.get(i).beams < level) {
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 < n && g.get(j + 1).beams >= level) j++;
                float xa, xb;
                if (j > i) {
                    xa = sx[i];
                    xb = sx[j] + t;
                } else {
                    float len = 1.1f * s;
                    if (n > 1) {
                        float gap = i + 1 < n ? sx[i + 1] - sx[i] : sx[i] - sx[i - 1];
                        len = Math.min(len, 0.6f * gap);
                    }
                    boolean right = i == 0 || (i < n - 1 && !isDottedBefore(g, i));
                    if (i == n - 1) right = false;
                    if (right) {
                        xa = sx[i];
                        xb = sx[i] + t + len;
                    } else {
                        xa = sx[i] - len;
                        xb = sx[i] + t;
                    }
                }
                float ya = y0 + slope * (xa - sx[0]);
                float yb = y0 + slope * (xb - sx[0]);
                if (up) {
                    sys.beams.add(new Beam(staff, xa, ya + off, xb, yb + off, bt));
                } else {
                    sys.beams.add(new Beam(staff, xa, ya - off - bt, xb, yb - off - bt, bt));
                }
                i = j + 1;
            }
        }
    }

    private static boolean isDottedBefore(List<ElemBox> g, int i) {
        Element prev = g.get(i - 1).e;
        return prev.value() != null && prev.value().dots() > 0;
    }

    private static void tuplet(SysBox sys, List<ElemBox> g, float s) {
        Element first = g.get(0).e;
        int number = first.tuplet().actual();
        boolean above = true;
        for (ElemBox eb : g) {
            if (!eb.isRest()) {
                above = eb.stemUp || !eb.hasStem;
                break;
            }
        }
        float headW = Glyph.NOTEHEAD_BLACK.right() * s;
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE;
        float yTop = Float.MAX_VALUE, yBot = -Float.MAX_VALUE;
        for (ElemBox eb : g) {
            x0 = Math.min(x0, eb.x);
            x1 = Math.max(x1, eb.x + headW);
            yTop = Math.min(yTop, eb.yMin);
            yBot = Math.max(yBot, eb.yMax);
        }
        float baseline;
        float h = 1.5f * s;
        if (above) {
            baseline = Math.min(yTop - 0.5f * s, -0.6f * s);
        } else {
            baseline = Math.max(yBot + 0.5f * s + h, 4f * s + 0.6f * s + h);
        }
        boolean oneBeam = true;
        for (ElemBox eb : g) oneBeam &= !eb.isRest() && eb.beamed && eb.e.beamGroup() == first.beamGroup();
        TupletMark mk = new TupletMark(g.get(0).staff, number, (x0 + x1) / 2f, baseline, oneBeam ? 0 : above ? 1 : -1, x0, x1);
        sys.tuplets.add(mk);
    }

    // ------------------------------------------------------------------ ⑥ 延音线

    private static void ties(MeasBox[] mb, List<SysBox> systems, float s) {
        Map<Long, List<ElemBox>> seq = new LinkedHashMap<>();
        for (MeasBox b : mb) {
            for (ElemBox eb : b.elems) {
                if (eb.isRest()) continue;
                seq.computeIfAbsent(key(eb.staff, eb.voiceIndex), q -> new ArrayList<>()).add(eb);
            }
        }
        // 元素 → 所在小节（用来找行）
        Map<ElemBox, MeasBox> owner = new HashMap<>();
        for (MeasBox b : mb) for (ElemBox eb : b.elems) owner.put(eb, b);
        float headPad = 0.12f * s;
        for (List<ElemBox> list : seq.values()) {
            for (int i = 0; i + 1 < list.size(); i++) {
                ElemBox a = list.get(i);
                ElemBox bx = list.get(i + 1);
                int n = a.heads.length;
                for (int k = 0; k < n; k++) {
                    HeadBox h = a.heads[k];
                    if (!h.head.tieToNext()) continue;
                    HeadBox target = null;
                    for (HeadBox hb : bx.heads) if (hb.head.midi() == h.head.midi()) target = hb;
                    if (target == null) continue;
                    int dir;
                    if (n == 1) dir = a.stemUp ? 1 : -1;
                    else if (k * 2 + 1 > n) dir = -1;
                    else if (k * 2 + 1 < n) dir = 1;
                    else dir = a.stemUp ? 1 : -1;
                    float hw = h.glyph.right() * s;
                    float ax = a.x + h.dx + hw;
                    if (h.dots.length > 0) ax = Math.max(ax, a.x + h.dots[h.dots.length - 2] + 0.4f * s);
                    ax += headPad;
                    float bxl = bx.x + target.dx - headPad;
                    float ya = h.y + dir * 0.45f * s;
                    float yb = target.y + dir * 0.45f * s;
                    SysBox sa = systems.get(owner.get(a).system);
                    SysBox sb = systems.get(owner.get(bx).system);
                    if (sa == sb) {
                        sa.ties.add(new TieSeg(a.staff, ax, bxl, ya, dir));
                    } else {
                        sa.ties.add(new TieSeg(a.staff, ax, Math.max(ax + 1.5f * s, sa.x1 - 0.4f * s), ya, dir));
                        float start = Math.max(sb.headerEnd + 0.1f * s, bxl - 3f * s);
                        sb.ties.add(new TieSeg(bx.staff, Math.min(start, bxl - 1.2f * s), bxl, yb, dir));
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ ⑦ 纵向堆叠

    private static void stack(List<SysBox> systems, MeasBox[] mb, LayoutParams p, int staffCount) {
        float s = p.staffSpace();
        float cursor = p.marginTop();
        int lastStaff = staffCount - 1;
        for (SysBox sys : systems) {
            float minY = -(NUMBER_LIFT * s + NUMBER_H);
            float maxY = 4f * s;
            for (int j = sys.first; j <= sys.last; j++) {
                for (ElemBox eb : mb[j].elems) {
                    if (eb.staff == 0) minY = Math.min(minY, eb.yMin);
                    if (eb.staff == lastStaff) maxY = Math.max(maxY, eb.yMax);
                }
            }
            for (TupletMark t : sys.tuplets) {
                if (t.staff() == 0) minY = Math.min(minY, t.baseline() - 1.5f * s);
                if (t.staff() == lastStaff) maxY = Math.max(maxY, t.baseline());
            }
            for (TieSeg t : sys.ties) {
                if (t.staff() == 0) minY = Math.min(minY, t.y() - 1.2f * s);
                if (t.staff() == lastStaff) maxY = Math.max(maxY, t.y() + 1.2f * s);
            }
            sys.above = Math.max(MIN_REACH * s, -minY + 0.5f * s);
            sys.below = Math.max(MIN_REACH * s, maxY - 4f * s + 0.5f * s);
            sys.top = cursor;
            sys.staffTop = new float[staffCount];
            sys.staffTop[0] = cursor + sys.above;
            for (int k = 1; k < staffCount; k++) {
                // 两行谱表之间：至少 grandStaffGap，内容（上行往下伸、下行往上伸）多时加大
                float down = 4f * s, up = 0f;
                for (int j = sys.first; j <= sys.last; j++) {
                    for (ElemBox eb : mb[j].elems) {
                        if (eb.staff == k - 1) down = Math.max(down, eb.yMax);
                        if (eb.staff == k) up = Math.min(up, eb.yMin);
                    }
                }
                for (TupletMark t : sys.tuplets) {
                    if (t.staff() == k - 1) down = Math.max(down, t.baseline());
                    if (t.staff() == k) up = Math.min(up, t.baseline() - 1.5f * s);
                }
                float need = (down - 4f * s) + (-up) + 1.0f * s;
                sys.staffTop[k] = sys.staffTop[k - 1] + 4f * s + Math.max(p.grandStaffGap(), need);
            }
            sys.bottom = sys.staffTop[lastStaff] + 4f * s + sys.below;
            cursor = sys.bottom + p.systemGap();
        }
    }
}
