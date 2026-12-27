package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.engrave.Boxes.ElemBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.HeadBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.MeasBox;
import io.github.ch3225.fifteenkey.core.engrave.Boxes.SysBox;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 排版几何不变量。 */
class EngraveGeometryTest {
    static final LayoutParams P = LayoutParams.defaults(420f);
    static final float EPS = 0.01f;

    static PageLayout lay(Score s, int min) {
        return Engraver.layout(Samples.notate(s, min), P);
    }

    static Map<String, PageLayout> all() {
        Map<String, PageLayout> m = new LinkedHashMap<>();
        m.put("twinkle", lay(Samples.twinkle(), 1));
        m.put("features", lay(Samples.features(), 1));
        m.put("grand", lay(Samples.grand(), 1));
        m.put("chords", lay(Samples.chords(), 1));
        m.put("keySharps", lay(Samples.keySharps(), 1));
        m.put("keyFlats", lay(Samples.keyFlats(), 1));
        m.put("meters", lay(Samples.meters(), 1));
        m.put("extremes", lay(Samples.extremes(), 1));
        m.put("longNote", lay(Samples.longNote(), 1));
        m.put("legacy", lay(Samples.legacy(), 1));
        m.put("many", lay(Samples.many(24), 1));
        m.put("empty", lay(Samples.empty(), 4));
        m.put("emptyGrand", lay(emptyGrand(), 6));
        m.put("tuplets", lay(Samples.tuplets(), 1));
        return m;
    }

    static Score emptyGrand() {
        return new Score(new ScoreMeta("g", "", 0), TempoMap.constant(12000), Samples.meter(3, 4), KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.GRAND, List.of())));
    }

    @Test
    void measuresTileSystemsAndJustifiedSystemsFillWidth() {
        all().forEach((name, l) -> {
            int expectFirst = 0;
            for (int si = 0; si < l.systemCount(); si++) {
                SysBox sy = l.sys[si];
                assertEquals(expectFirst, sy.first, name);
                Rect sb = l.systemBounds(si);
                assertEquals(P.marginX(), sb.x(), EPS, name);
                float x = sb.x();
                for (int m = sy.first; m <= sy.last; m++) {
                    assertEquals(si, l.systemOfMeasure(m), name);
                    Rect r = l.measureBounds(m);
                    assertEquals(x, r.x(), EPS, name + " m" + m + " 左端接上一小节");
                    assertTrue(r.w() > 0, name);
                    x = r.right();
                }
                assertEquals(sb.right(), x, EPS, name);
                if (si < l.systemCount() - 1) {
                    assertTrue(sy.justified, name);
                }
                if (sy.justified) {
                    assertEquals(P.pageWidth() - P.marginX(), sb.right(), 0.05f, name + " 行宽");
                }
                assertTrue(sb.right() <= P.pageWidth() - P.marginX() + 0.05f, name + " 不超出纸面");
                expectFirst = sy.last + 1;
            }
            assertEquals(l.measureCount(), expectFirst, name);
            // 行在纵向依次排开不重叠
            for (int si = 1; si < l.systemCount(); si++) {
                assertTrue(l.systemBounds(si).y() >= l.systemBounds(si - 1).bottom(), name);
            }
            assertTrue(l.height() >= l.systemBounds(l.systemCount() - 1).bottom(), name);
        });
    }

    @Test
    void xOfTickStrictlyIncreasingInsideSystem() {
        all().forEach((name, l) -> {
            for (int si = 0; si < l.systemCount(); si++) {
                SysBox sy = l.sys[si];
                int t0 = l.mb[sy.first].m.startTick(), t1 = l.mb[sy.last].m.endTick();
                float prev = -Float.MAX_VALUE;
                for (int t = t0; t < t1; t += 30) {
                    float x = l.xOfTick(si, t);
                    assertTrue(x > prev, name + " tick " + t);
                    assertEquals(x, l.xOfTick(t), EPS, name);
                    prev = x;
                }
                assertTrue(l.xOfTick(si, t1) > prev, name);
            }
        });
    }

    @Test
    void tickAtInvertsXOfTickAtElementStarts() {
        all().forEach((name, l) -> {
            for (MeasBox b : l.mb) {
                for (ElemBox eb : b.elems) {
                    if (eb.e.wholeBarRest()) continue;
                    int t = eb.e.tick();
                    assertEquals(t, l.tickAt(b.m.index(), l.xOfTick(t)), name + " m" + b.m.index());
                    assertEquals(eb.x, l.xOfTick(t), EPS, name + " 元素 x = xOfTick");
                }
            }
        });
    }

    @Test
    void snapTickReturnsGridPointsInsideMeasure() {
        Random rnd = new Random(7);
        int[] grids = {1920, 960, 480, 240, 120, 60, 720, 160};
        all().forEach((name, l) -> {
            for (int m = 0; m < l.measureCount(); m++) {
                Rect r = l.measureBounds(m);
                MeasBox b = l.mb[m];
                for (int k = 0; k < 40; k++) {
                    float x = r.x() - 10 + rnd.nextFloat() * (r.w() + 20);
                    int g = grids[rnd.nextInt(grids.length)];
                    int t = l.snapTick(m, x, g);
                    assertTrue(t >= b.m.startTick() && t < b.m.endTick(), name);
                    assertEquals(0, (t - b.m.startTick()) % g, name + " 网格点");
                    // 最近：不比相邻网格点差
                    float d = Math.abs(l.xOfTick(t) - x);
                    if (t + g < b.m.endTick()) assertTrue(d <= Math.abs(l.xOfTick(t + g) - x) + EPS, name);
                    if (t - g >= b.m.startTick()) assertTrue(d <= Math.abs(l.xOfTick(t - g) - x) + EPS, name);
                }
            }
        });
        // 空小节：等分线性，第 3 拍在中点
        PageLayout e = lay(Samples.empty(), 4);
        MeasBox b = e.mb[1];
        float xa = e.xOfTick(b.m.startTick()), xb = e.barX(b);
        float mid = (xa + xb) / 2f;
        assertEquals(b.m.startTick() + 960, e.snapTick(1, mid + 0.5f, 480));
        assertEquals(b.m.startTick() + 960, e.tickAt(1, mid), 1);
    }

    @Test
    void hitTestOnHeadCentreReturnsThatHead() {
        all().forEach((name, l) -> {
            int n = 0;
            for (MeasBox b : l.mb) {
                SysBox sy = l.sys[b.system];
                for (ElemBox eb : b.elems) {
                    for (HeadBox h : eb.heads) {
                        Rect r = l.headRect(sy, eb, h);
                        Hit hit = l.hitTest(r.centerX(), r.centerY());
                        assertEquals(Hit.Kind.HEAD, hit.kind(), name);
                        assertEquals(h.key, hit.headKey(), name);
                        assertEquals(eb.staff, hit.staff(), name);
                        assertEquals(b.m.index(), hit.measure(), name);
                        assertEquals(h.pos, hit.staffPosition(), name);
                        n++;
                    }
                }
            }
            if (!name.startsWith("empty")) assertTrue(n > 0, name);
        });
    }

    @Test
    void headBoundsAreFirstPieceAndCentredOnPosition() {
        all().forEach((name, l) -> {
            Set<HeadKey> seen = new HashSet<>();
            for (MeasBox b : l.mb) {
                SysBox sy = l.sys[b.system];
                for (ElemBox eb : b.elems) {
                    for (HeadBox h : eb.heads) {
                        Rect r = l.headRect(sy, eb, h);
                        assertEquals(l.yOfPosition(sy.index, eb.staff, h.pos), r.centerY(), EPS, name);
                        if (seen.add(h.key)) assertEquals(r, l.headBounds(h.key), name + " 第一片");
                    }
                }
            }
            assertNull(l.headBounds(new HeadKey(99, 0, 60)));
        });
    }

    @Test
    void hitTestStaffPositionInBothClefs() {
        PageLayout l = lay(emptyGrand(), 6);
        float s = P.staffSpace();
        for (int si = 0; si < l.systemCount(); si++) {
            Rect m = l.measureBounds(l.sys[si].first);
            float x = m.x() + m.w() * 0.7f;
            for (int staff = 0; staff < 2; staff++) {
                // 两行之间的空白按中线分给两行（默认间距 7 S = 14 格）
                int lo = staff == 0 ? -6 : -10, hi = staff == 0 ? 18 : 14;
                for (int pos = lo; pos <= hi; pos++) {
                    float y = l.yOfPosition(si, staff, pos);
                    for (float off : new float[]{0f, 0.2f * s, -0.2f * s}) {
                        Hit h = l.hitTest(x, y + off);
                        assertEquals(Hit.Kind.STAFF, h.kind());
                        assertEquals(staff, h.staff(), "staff pos " + pos);
                        assertEquals(pos, h.staffPosition());
                        assertEquals(si, h.system());
                        assertEquals(l.sys[si].first, h.measure());
                        assertEquals(l.tickAt(h.measure(), x), h.tick());
                    }
                }
            }
            // 两行谱表正中间的上下两侧各归近的那行
            float mid = (l.staffTop(si, 0) + 4 * s + l.staffTop(si, 1)) / 2f;
            assertEquals(0, l.hitTest(x, mid - 1).staff());
            assertEquals(1, l.hitTest(x, mid + 1).staff());
        }
        // 单行低音谱表：第二间 = 位置 3（C3）
        PageLayout b = lay(Samples.keyFlats(), 1);
        Rect m = b.measureBounds(0);
        Hit h = b.hitTest(m.right() - 2, b.yOfPosition(0, 0, 3) + 0.1f * s);
        assertEquals(Hit.Kind.STAFF, h.kind());
        assertEquals(3, h.staffPosition());
        // 远离谱表 / 纸面之外 → NONE
        assertEquals(Hit.Kind.NONE, b.hitTest(m.x() + 5, b.staffTop(0, 0) - 7 * s).kind());
        assertEquals(Hit.Kind.NONE, b.hitTest(P.pageWidth() + 50, b.staffTop(0, 0)).kind());
    }

    // ------------------------------------------------------------------ 绘制

    /** 记录每个图元的包围盒与当时是否在裁剪内。 */
    static final class Recorder implements ScoreCanvas {
        final List<float[]> prims = new ArrayList<>();
        final List<int[]> clips = new ArrayList<>();
        int depth;
        int outsideClip;

        void add(float x0, float y0, float x1, float y1) {
            if (depth == 0) outsideClip++;
            prims.add(new float[]{Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1)});
        }

        @Override
        public void glyph(Glyph g, float x, float y, float ss, int argb) {
            add(x + g.left() * ss, y - g.top() * ss, x + g.right() * ss, y - g.bottom() * ss);
        }

        @Override
        public void rect(float x, float y, float w, float h, int argb) {
            add(x, y, x + w, y + h);
        }

        @Override
        public void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb) {
            add(Math.min(Math.min(x1, x2), Math.min(x3, x4)), Math.min(Math.min(y1, y2), Math.min(y3, y4)),
                    Math.max(Math.max(x1, x2), Math.max(x3, x4)), Math.max(Math.max(y1, y2), Math.max(y3, y4)));
        }

        @Override
        public void textScaled(String text, float x, float y, float scale, int argb) {
            add(x, y, x + 6 * scale * text.length(), y + 8 * scale);
        }

        @Override
        public void pushClip(int x, int y, int w, int h) {
            clips.add(new int[]{x, y, w, h});
            depth++;
        }

        @Override
        public void popClip() {
            depth--;
        }

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
            add(x, y, x + w, y + h);
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
            add(x1, y1, x2, y2);
        }

        @Override
        public void text(String text, int x, int y, int argb) {
            add(x, y, x + 6 * text.length(), y + 8);
        }

        @Override
        public int textWidth(String text) {
            return 6 * text.length();
        }

        @Override
        public String translate(String key) {
            return key;
        }
    }

    @Test
    void drawOnlyTouchesVisibleSystemsAndStaysClipped() {
        PageLayout l = lay(Samples.many(24), 1);
        assertTrue(l.systemCount() >= 4);
        float oy = 30 - l.systemBounds(2).y();     // 第 2 行（0 起）顶端在屏幕 y = 30
        float clipTop = 40, clipBottom = 140;
        Ghost g = new Ghost(0, l.mb[l.sys[0].first].m.startTick(), 4, new io.github.ch3225.fifteenkey.core.score
                .NotatedValue(2, 0), null);
        RenderState st = new RenderState(EngraveTheme.light(), Set.of(), g, 0f);
        Recorder rec = new Recorder();
        l.draw(rec, 5, oy, clipTop, clipBottom, st);
        assertEquals(0, rec.outsideClip);
        assertEquals(0, rec.depth);
        assertEquals(1, rec.clips.size());
        assertEquals((int) clipTop, rec.clips.get(0)[1]);
        assertTrue(rec.clips.get(0)[1] + rec.clips.get(0)[3] >= clipBottom);
        assertFalse(rec.prims.isEmpty());
        Set<Integer> visible = new HashSet<>();
        for (int si = 0; si < l.systemCount(); si++) {
            Rect r = l.systemBounds(si);
            if (oy + r.bottom() >= clipTop && oy + r.y() <= clipBottom) visible.add(si);
        }
        assertTrue(visible.contains(2));
        assertFalse(visible.contains(0));   // 第 0 行的预览音符、第 0 tick 的播放线都不该画
        float slack = 2 * P.staffSpace();
        for (float[] p : rec.prims) {
            boolean inSome = false;
            for (int si : visible) {
                Rect r = l.systemBounds(si);
                if (p[3] >= oy + r.y() - slack && p[1] <= oy + r.bottom() + slack) inSome = true;
            }
            assertTrue(inSome, "图元落在不可见的行里: y " + p[1] + ".." + p[3]);
        }
    }

    @Test
    void layoutOf500MeasuresIsFastAndDrawTouchesOneScreenful() {
        NotatedPart np = Samples.notate(Samples.many(500), 1);
        Engraver.layout(np, P);   // 预热
        long t0 = System.nanoTime();
        PageLayout l = Engraver.layout(np, P);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(500, l.measureCount());
        assertTrue(ms < 1000, "layout took " + ms + " ms");
        float oy = -l.height() / 2f;
        float screenH = 240;
        Recorder rec = new Recorder();
        long t1 = System.nanoTime();
        l.draw(rec, 0, oy, 0, screenH, RenderState.plain(EngraveTheme.light()));
        long drawMs = (System.nanoTime() - t1) / 1_000_000;
        Set<Integer> touched = new HashSet<>();
        for (float[] p : rec.prims) {
            float cy = (p[1] + p[3]) / 2f - oy;
            touched.add(l.systemAtY(cy));
        }
        assertFalse(touched.isEmpty());
        for (int si : touched) {
            Rect r = l.systemBounds(si);
            assertTrue(oy + r.bottom() >= -2 * P.staffSpace() && oy + r.y() <= screenH + 2 * P.staffSpace(),
                    "画了屏幕外的行 " + si);
        }
        assertTrue(touched.size() <= 4, "touched " + touched.size());
        assertTrue(rec.prims.size() < 3000, "prims " + rec.prims.size());
        assertTrue(drawMs < 200, "draw took " + drawMs + " ms");
        System.out.println("[engrave] 500 小节 layout " + ms + " ms, " + l.systemCount() + " 行; 一屏 draw "
                + rec.prims.size() + " 图元 / " + touched.size() + " 行, " + drawMs + " ms");
    }
}
