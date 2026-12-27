package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.engrave.Boxes.ElemBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.HeadBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.MeasBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.SysBox;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;

import java.util.HashMap;
import java.util.Map;

import static io.github.ch3225.fifteenkey.core.engrave.Metrics.*;

/**
 * 一个声部排好的谱面。坐标：GUI 像素，y 向下，原点 (0,0) 是纸面内容区左上角（"排版坐标"）。
 * 画图时调用方给出排版原点在屏幕上的位置（originX/originY），滚动 = 改变 originY。
 *
 * <p>tick ↔ x：每个小节内按"各列（元素起点）的 x + 小节线 x"做分段线性映射，空小节即为线性。
 * 这里的 x 指符头（正常位置）的左缘，与预览音符、tickAt/snapTick 一致。</p>
 */
public final class PageLayout {
    final NotatedPart part;
    final LayoutParams params;
    final MeasBox[] mb;
    final SysBox[] sys;
    final int staffCount;
    final float s;
    private final float height;
    private final Map<HeadKey, Object[]> firstHead = new HashMap<>();

    PageLayout(NotatedPart part, LayoutParams params, MeasBox[] mb, SysBox[] sys, int staffCount) {
        this.part = part;
        this.params = params;
        this.mb = mb;
        this.sys = sys;
        this.staffCount = staffCount;
        this.s = params.staffSpace();
        this.height = sys.length == 0 ? 2 * params.marginTop() : sys[sys.length - 1].bottom + params.marginTop();
        for (MeasBox b : mb) {
            for (ElemBox eb : b.elems) {
                for (HeadBox h : eb.heads) firstHead.putIfAbsent(h.key, new Object[]{b, eb, h});
            }
        }
    }

    public float width() {
        return params.pageWidth();
    }

    public float height() {
        return height;
    }

    public int systemCount() {
        return sys.length;
    }

    public int measureCount() {
        return mb.length;
    }

    /** 排版参数。 */
    public LayoutParams params() {
        return params;
    }

    /**
     * 画谱面：只画与纵向范围 [clipTop, clipBottom]（屏幕坐标）相交的行，并把绘制裁剪在该范围内。
     *
     * @param originX 排版原点在屏幕上的 x
     * @param originY 排版原点在屏幕上的 y（滚动时改变它）
     */
    public void draw(ScoreCanvas c, float originX, float originY, float clipTop, float clipBottom, RenderState state) {
        Painter.draw(this, c, originX, originY, clipTop, clipBottom, state);
    }

    // ------------------------------------------------------------------ 查询

    /** 小节所在的行。 */
    public int systemOfMeasure(int measure) {
        return mb[clampMeasure(measure)].system;
    }

    /** tick 所在的小节（tick 超出范围时取首/末小节）。 */
    public int measureAtTick(int tick) {
        int lo = 0, hi = mb.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (mb[mid].m.startTick() <= tick) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** 第 system 行第 staff 行谱表最上线的 y。 */
    public float staffTop(int system, int staff) {
        SysBox sy = sys[system];
        return sy.staffTop[Math.max(0, Math.min(staffCount - 1, staff))];
    }

    /** 谱表位置的 y（0 = 最下线，每 +1 升半个 staff space）。 */
    public float yOfPosition(int system, int staff, int staffPosition) {
        return staffTop(system, staff) + posY(staffPosition, s);
    }

    /** 小节范围：x 从左小节线（行首为谱表左端）到右小节线，y 为整行的上下范围。 */
    public Rect measureBounds(int measure) {
        MeasBox b = mb[clampMeasure(measure)];
        SysBox sy = sys[b.system];
        return new Rect(b.xStart, sy.top, b.xEnd - b.xStart, sy.bottom - sy.top);
    }

    /** 行范围：x 从谱表左端到最后一条小节线，y 含上下留白（内容 + 至少 4 个 staff space）。 */
    public Rect systemBounds(int system) {
        SysBox sy = sys[system];
        return new Rect(sy.x0, sy.top, sy.x1 - sy.x0, sy.bottom - sy.top);
    }

    /** 符头范围（该事件第一片的符头）；没有该符头时返回 null。 */
    public Rect headBounds(HeadKey key) {
        Object[] f = firstHead.get(key);
        if (f == null) return null;
        MeasBox b = (MeasBox) f[0];
        return headRect(sys[b.system], (ElemBox) f[1], (HeadBox) f[2]);
    }

    Rect headRect(SysBox sy, ElemBox eb, HeadBox h) {
        float top = sy.staffTop[eb.staff];
        return new Rect(eb.x + h.dx, top + h.y - 0.5f * s, Metrics.width(h.glyph) * s, s);
    }

    /** 小节内 x 处的 tick（分段线性，结果夹在 [小节起点, 小节终点 − 1]）。 */
    public int tickAt(int measure, float x) {
        MeasBox b = mb[clampMeasure(measure)];
        int start = b.m.startTick(), end = b.m.endTick();
        int n = b.colTicks.length;
        if (x <= b.colX[0]) return start;
        for (int i = 0; i < n; i++) {
            float xa = b.colX[i];
            float xb = i + 1 < n ? b.colX[i + 1] : barX(b);
            int ta = b.colTicks[i];
            int tb = i + 1 < n ? b.colTicks[i + 1] : end;
            if (x < xb) {
                int t = Math.round(ta + (x - xa) / (xb - xa) * (tb - ta));
                return Math.max(start, Math.min(end - 1, t));
            }
        }
        return Math.max(start, end - 1);
    }

    /**
     * 吸附：小节内 gridTicks 的整数倍（按拍子相对位置算，不超出小节）中 x 离鼠标最近的那个；小节起点总是候选。
     * 弱起小节的网格从整小节的拍位对齐（弱起长度不是网格整数倍时，起点之后第一个网格点才是整拍位）。
     */
    public int snapTick(int measure, float x, int gridTicks) {
        MeasBox b = mb[clampMeasure(measure)];
        if (gridTicks <= 0) return tickAt(measure, x);
        int start = b.m.startTick(), end = b.m.endTick();
        int best = start;
        float bestD = Math.abs(xInMeasure(b, start) - x);
        int first = b.m.metricStartTick() + -Math.floorDiv(b.m.metricStartTick() - start, gridTicks) * gridTicks;
        for (int t = first; t < end; t += gridTicks) {
            float d = Math.abs(xInMeasure(b, t) - x);
            if (d < bestD) {
                bestD = d;
                best = t;
            }
        }
        return best;
    }

    /** tick 的 x（在 tick 所在小节所在的行里；小节交界处的 tick 归后一小节）。 */
    public float xOfTick(int tick) {
        if (mb.length == 0) return 0;
        MeasBox last = mb[mb.length - 1];
        if (tick >= last.m.endTick()) return barX(last);
        return xInMeasure(mb[measureAtTick(tick)], tick);
    }

    /** 指定行里 tick 的 x；行末小节终点的 tick 映射到该行最后一条小节线，范围外夹到行首/行尾。 */
    public float xOfTick(int system, int tick) {
        return xOfTickF(system, tick);
    }

    float xOfTickF(int system, double tick) {
        SysBox sy = sys[system];
        MeasBox first = mb[sy.first], last = mb[sy.last];
        if (tick <= first.m.startTick()) return first.colX[0];
        if (tick >= last.m.endTick()) return barX(last);
        int m = measureAtTick((int) Math.floor(tick));
        return xInMeasure(mb[m], tick);
    }

    /** 小节内 tick → x（分段线性）。 */
    float xInMeasure(MeasBox b, double tick) {
        int n = b.colTicks.length;
        if (tick <= b.colTicks[0]) return b.colX[0];
        for (int i = 0; i < n; i++) {
            int ta = b.colTicks[i];
            int tb = i + 1 < n ? b.colTicks[i + 1] : b.m.endTick();
            if (tick < tb || i == n - 1) {
                float xa = b.colX[i];
                float xb = i + 1 < n ? b.colX[i + 1] : barX(b);
                double f = Math.min(1.0, (tick - ta) / (double) (tb - ta));
                return (float) (xa + f * (xb - xa));
            }
        }
        return barX(b);
    }

    /** 小节线（终止线为其细线左侧之前的位置）的 x。 */
    float barX(MeasBox b) {
        return b.xEnd - b.endExtra;
    }

    private int clampMeasure(int m) {
        return Math.max(0, Math.min(mb.length - 1, m));
    }

    /** y 所在的行：以相邻两行之间空白的中线为界（首行向上、末行向下无限延伸）。 */
    public int systemAtY(float y) {
        int lo = 0, hi = sys.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            float boundary = (sys[mid].bottom + sys[mid + 1].top) / 2f;
            if (y < boundary) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }

    /** 命中测试（排版坐标）。 */
    public Hit hitTest(float x, float y) {
        if (sys.length == 0) return Hit.NONE;
        int si = systemAtY(y);
        SysBox sy = sys[si];
        if (x < sy.x0 - s || x > sy.x1 + s) return Hit.NONE;
        // 1) 符头（带容差，取中心最近的）
        float tol = HEAD_TOL * s;
        ElemBox bestE = null;
        HeadBox bestH = null;
        int bestM = -1;
        float bestD = Float.MAX_VALUE;
        for (int j = sy.first; j <= sy.last; j++) {
            for (ElemBox eb : mb[j].elems) {
                for (HeadBox h : eb.heads) {
                    Rect r = headRect(sy, eb, h);
                    if (x >= r.x() - tol && x <= r.right() + tol && y >= r.y() - tol && y <= r.bottom() + tol) {
                        float dx = x - r.centerX(), dy = y - r.centerY();
                        float d = dx * dx + dy * dy;
                        if (d < bestD) {
                            bestD = d;
                            bestE = eb;
                            bestH = h;
                            bestM = j;
                        }
                    }
                }
            }
        }
        if (bestH != null) {
            return new Hit(Hit.Kind.HEAD, si, bestM, bestE.staff, bestE.voiceIndex, bestE.eventTick,
                    bestH.head.midi(), bestH.pos, bestE.e.tick());
        }
        // 2) 谱表：取离得近的那行谱表
        int staff = 0;
        float bestDist = Float.MAX_VALUE;
        for (int k = 0; k < staffCount; k++) {
            float top = sy.staffTop[k], bot = top + 4 * s;
            float d = y < top ? top - y : y > bot ? y - bot : 0;
            if (d < bestDist) {
                bestDist = d;
                staff = k;
            }
        }
        if (bestDist > HIT_REACH * s) return Hit.NONE;
        float top = sy.staffTop[staff];
        int pos = Math.round((top + 4 * s - y) / (s / 2f));
        int measure = sy.last;
        for (int j = sy.first; j <= sy.last; j++) {
            if (x < mb[j].xEnd) {
                measure = j;
                break;
            }
        }
        return new Hit(Hit.Kind.STAFF, si, measure, staff, -1, -1, -1, pos, tickAt(measure, x));
    }
}
