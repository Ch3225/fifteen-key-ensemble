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
import io.github.ch3225.fifteenkey.core.notate.Notator;

import static io.github.ch3225.fifteenkey.core.engrave.Metrics.*;

/** 把 {@link PageLayout} 画到 {@link ScoreCanvas}。 */
final class Painter {
    private final PageLayout L;
    private final ScoreCanvas c;
    private final float ox;
    private final float oy;
    private final float s;
    private final RenderState st;
    private final EngraveTheme th;

    private Painter(PageLayout l, ScoreCanvas c, float ox, float oy, RenderState st) {
        this.L = l;
        this.c = c;
        this.ox = ox;
        this.oy = oy;
        this.s = l.s;
        this.st = st;
        this.th = st.theme();
    }

    static void draw(PageLayout l, ScoreCanvas c, float ox, float oy, float clipTop, float clipBottom, RenderState st) {
        if (clipBottom <= clipTop || l.sys.length == 0) return;
        Painter p = new Painter(l, c, ox, oy, st);
        c.pushClip((int) Math.floor(ox), (int) Math.floor(clipTop), (int) Math.ceil(l.width()) + 1,
                (int) Math.ceil(clipBottom - clipTop) + 1);
        try {
            // 第一个可见行（二分），之后顺序画到不可见为止
            int lo = 0, hi = l.sys.length - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (oy + l.sys[mid].bottom < clipTop) lo = mid + 1;
                else hi = mid;
            }
            for (int i = lo; i < l.sys.length; i++) {
                SysBox sy = l.sys[i];
                if (oy + sy.top > clipBottom) break;
                if (oy + sy.bottom < clipTop) continue;
                p.system(sy);
            }
            Ghost g = st.ghostOrNull();
            if (g != null && g.value() != null) p.ghost(g, clipTop, clipBottom);
            if (st.playheadTickOrNegative() >= 0) p.playhead(st.playheadTickOrNegative(), clipTop, clipBottom);
        } finally {
            c.popClip();
        }
    }

    private boolean visible(SysBox sy, float clipTop, float clipBottom) {
        return oy + sy.bottom >= clipTop && oy + sy.top <= clipBottom;
    }

    // ------------------------------------------------------------------ 行

    private void system(SysBox sy) {
        int last = L.staffCount - 1;
        float lw = STAFF_LINE * s;
        for (int k = 0; k <= last; k++) {
            float top = oy + sy.staffTop[k];
            for (int i = 0; i < 5; i++) c.rect(ox + sy.x0, top + i * s - lw / 2f, sy.x1 - sy.x0, lw, th.staffLine());
        }
        float sysTop = oy + sy.staffTop[0], sysBot = oy + sy.staffTop[last] + 4 * s;
        if (L.staffCount > 1) {
            float bt = BAR_THIN * s;
            c.rect(ox + sy.x0, sysTop - lw / 2f, bt, sysBot - sysTop + lw, th.ink());
            float h = sysBot - sysTop;
            float bss = h / 4f;
            Glyph br = Glyph.BRACE;
            c.glyph(br, ox + sy.x0 - 0.35f * s - br.right() * bss, sysBot, bss, th.ink());
        }
        // 行首记号
        for (int k = 0; k <= last; k++) {
            float top = oy + sy.staffTop[k];
            Clef clef = sy.clefs[k];
            c.glyph(clef == Clef.BASS ? Glyph.F_CLEF : Glyph.G_CLEF, ox + sy.clefX, top + posY(clefPos(clef), s), s,
                    th.ink());
            key(sy.keyX, top, clef, sy.fifths);
            if (sy.showTime) time(sy.timeX, top, sy.num, sy.den);
        }
        // 小节号（原大文字、整 GUI 像素位置：位图字体不缩放、不落在半个字形像素上）
        // 弱起小节没有号（number = 0，不印）；有弱起时第一个整小节是 1
        int number = L.mb[sy.first].m.number();
        if (number > 0) {
            c.text(Integer.toString(number), Math.round(ox + sy.x0), Math.round(sysTop - NUMBER_LIFT * s - NUMBER_H),
                    th.measureNumber());
        }
        for (int j = sy.first; j <= sy.last; j++) measure(sy, L.mb[j], sysTop, sysBot);
        for (Beam b : sy.beams) {
            float top = oy + sy.staffTop[b.staff()];
            c.quad(ox + b.x0(), top + b.y0(), ox + b.x1(), top + b.y1(), ox + b.x1(), top + b.y1() + b.t(),
                    ox + b.x0(), top + b.y0() + b.t(), th.ink());
        }
        for (TupletMark t : sy.tuplets) tupletNumber(t, oy + sy.staffTop[t.staff()]);
        for (TieSeg t : sy.ties) tie(t, oy + sy.staffTop[t.staff()]);
    }

    private void key(float x, float top, Clef clef, int fifths) {
        int n = Math.abs(fifths);
        boolean sharp = fifths > 0;
        Glyph g = sharp ? Glyph.ACCIDENTAL_SHARP : Glyph.ACCIDENTAL_FLAT;
        for (int i = 0; i < n; i++) {
            c.glyph(g, ox + x + i * keyStep(sharp) * s, top + posY(keyPos(clef, sharp, i), s), s, th.ink());
        }
    }

    private void time(float x, float top, int num, int den) {
        float w = timeWidth(num, den) * s;
        digits(num, x + (w - digitsWidth(num) * s) / 2f, top + posY(6, s));
        digits(den, x + (w - digitsWidth(den) * s) / 2f, top + posY(2, s));
    }

    private void digits(int v, float x, float y) {
        for (char ch : Integer.toString(v).toCharArray()) {
            Glyph g = timeDigit(ch - '0');
            c.glyph(g, ox + x, y, s, th.ink());
            x += g.advance() * s;
        }
    }

    private void measure(SysBox sy, MeasBox b, float sysTop, float sysBot) {
        int last = L.staffCount - 1;
        // 行中调号/拍号
        if (b != L.mb[sy.first] && (b.prefixKey || b.prefixTime)) {
            float x = b.xStart + SIG_GAP * s;
            for (int k = 0; k <= last; k++) {
                float top = oy + sy.staffTop[k];
                Clef clef = sy.clefs[k];
                float xx = x;
                if (b.prefixKey) {
                    key(xx, top, clef, b.m.fifths());
                    xx += keyWidth(b.m.fifths()) * s + SIG_GAP * s;
                }
                if (b.prefixTime) time(xx, top, b.m.num(), b.m.den());
            }
        }
        // 小节线
        float bt = BAR_THIN * s;
        float lw = STAFF_LINE * s;
        float h = sysBot - sysTop + lw;
        if (b.m.index() == L.mb.length - 1) {
            float tk = BAR_THICK * s;
            c.rect(ox + b.xEnd - tk, sysTop - lw / 2f, tk, h, th.ink());
            c.rect(ox + b.xEnd - tk - BAR_FINAL_GAP * s - bt, sysTop - lw / 2f, bt, h, th.ink());
        } else {
            c.rect(ox + b.xEnd - bt, sysTop - lw / 2f, bt, h, th.ink());
        }
        for (ElemBox eb : b.elems) element(eb, oy + sy.staffTop[eb.staff]);
    }

    // ------------------------------------------------------------------ 元素

    private void element(ElemBox eb, float top) {
        float x = ox + eb.x;
        if (eb.isRest()) {
            c.glyph(eb.restGlyph, x + eb.restDx, top + eb.restY, s, th.ink());
            for (int i = 0; i < eb.restDots.length; i += 2) {
                c.glyph(Glyph.AUGMENTATION_DOT, x + eb.restDots[i], top + eb.restDots[i + 1], s, th.ink());
            }
            return;
        }
        float lt = LEDGER * s;
        for (int i = 0; i < eb.ledgers.length; i += 3) {
            c.rect(x + eb.ledgers[i + 1], top + eb.ledgers[i] - lt / 2f, eb.ledgers[i + 2] - eb.ledgers[i + 1], lt,
                    th.staffLine());
        }
        for (HeadBox h : eb.heads) {
            int col = st.selected().contains(h.key) ? th.selected() : th.ink();
            c.glyph(h.glyph, x + h.dx, top + h.y, s, col);
            if (h.acc != null) c.glyph(h.acc, x + h.accDx, top + h.y, s, col);
            for (int i = 0; i < h.dots.length; i += 2) {
                c.glyph(Glyph.AUGMENTATION_DOT, x + h.dots[i], top + h.dots[i + 1], s, col);
            }
        }
        if (eb.hasStem) {
            float y0 = Math.min(eb.stemY0, eb.stemY1), y1 = Math.max(eb.stemY0, eb.stemY1);
            c.rect(x + eb.stemDx, top + y0, STEM * s, y1 - y0, th.ink());
            if (eb.flag != null) c.glyph(eb.flag, x + eb.flagDx, top + eb.flagY, s, th.ink());
        }
    }

    private void tupletNumber(TupletMark t, float top) {
        String str = Integer.toString(t.number());
        float w = 0;
        for (char ch : str.toCharArray()) w += tupletDigit(ch - '0').advance() * s;
        float x = ox + t.cx() - w / 2f;
        if (t.hook() != 0) {
            float lw = STAFF_LINE * s;
            float y = top + t.baseline() - Glyph.TUPLET_3.top() * s / 2f - lw / 2f;
            float gap = 0.3f * s;
            float hook = 0.6f * s;
            float x0 = ox + t.x0(), x1 = ox + t.x1();
            float hy = t.hook() > 0 ? y : y + lw - hook;
            c.rect(x0, y, x - gap - x0, lw, th.ink());
            c.rect(x + w + gap, y, x1 - x - w - gap, lw, th.ink());
            c.rect(x0, hy, lw, hook, th.ink());
            c.rect(x1 - lw, hy, lw, hook, th.ink());
        }
        for (char ch : str.toCharArray()) {
            Glyph g = tupletDigit(ch - '0');
            c.glyph(g, x, top + t.baseline(), s, th.ink());
            x += g.advance() * s;
        }
    }

    private void tie(TieSeg t, float top) {
        float len = t.x1() - t.x0();
        if (len <= 0.2f * s) return;
        float h = Math.max(0.3f * s, Math.min(0.9f * s, 0.12f * len));
        float thick = 0.17f * s;
        float end = 0.04f * s;
        int n = Math.max(6, Math.min(28, (int) (len / (0.7f * s))));
        float y = top + t.y();
        int dir = t.dir();
        float px = 0, po = 0, pi = 0;
        for (int k = 0; k <= n; k++) {
            float u = k / (float) n;
            float b = 4f * u * (1f - u);
            float xk = ox + t.x0() + len * u;
            float yo = y + dir * (h * b + end);
            float yi = y + dir * ((h - thick) * b);
            if (k > 0) c.quad(px, po, xk, yo, xk, yi, px, pi, th.ink());
            px = xk;
            po = yo;
            pi = yi;
        }
    }

    // ------------------------------------------------------------------ 预览音符、播放线

    private void ghost(Ghost g, float clipTop, float clipBottom) {
        int m = L.measureAtTick(g.tick());
        SysBox sy = L.sys[L.mb[m].system];
        if (!visible(sy, clipTop, clipBottom)) return;
        int staff = Math.max(0, Math.min(L.staffCount - 1, g.staff()));
        float top = oy + sy.staffTop[staff];
        float x = ox + L.xOfTick(sy.index, g.tick());
        int col = th.ghost();
        int type = Math.max(0, Math.min(6, g.value().type()));
        int pos = g.staffPosition();
        Glyph hg = headGlyph(type);
        float hw = hg.right() * s;
        float y = top + posY(pos, s);
        // 辅助竖线
        float gw = 0.15f * s;
        c.rect(x + hw / 2f - gw / 2f, top - 0.5f * s, gw, 5f * s, col);
        float lt = LEDGER * s;
        for (int l = -2; l >= pos; l -= 2) {
            c.rect(x - LEDGER_EXT * s, top + posY(l, s) - lt / 2f, hw + 2 * LEDGER_EXT * s, lt, col);
        }
        for (int l = 10; l <= pos; l += 2) {
            c.rect(x - LEDGER_EXT * s, top + posY(l, s) - lt / 2f, hw + 2 * LEDGER_EXT * s, lt, col);
        }
        c.glyph(hg, x, y, s, col);
        Accidental a = g.accidentalOrNone();
        if (a != null && a != Accidental.NONE) {
            Glyph ag = accGlyph(a);
            c.glyph(ag, x - ACC_GAP * s - ag.right() * s, y, s, col);
        }
        int dots = g.value().dots();
        if (dots > 0) {
            int p = Math.floorMod(pos, 2) == 0 ? pos + 1 : pos;
            for (int d = 0; d < dots; d++) {
                c.glyph(Glyph.AUGMENTATION_DOT, x + hw + (DOT_GAP + d * DOT_STEP) * s, top + posY(p, s), s, col);
            }
        }
        if (type >= 1) {
            boolean up = Notator.stemUp(pos, pos);
            float len = (STEM_LEN + flagExtra(type)) * s;
            float mid = top + posY(4, s);
            float sx, y0, y1;
            if (up) {
                sx = x + hg.stemUpSEx() * s - STEM * s;
                y0 = y - hg.stemUpSEy() * s;
                y1 = Math.min(y - len, mid);
            } else {
                sx = x + hg.stemDownNWx() * s;
                y0 = y - hg.stemDownNWy() * s;
                y1 = Math.max(y + len, mid);
            }
            c.rect(sx, Math.min(y0, y1), STEM * s, Math.abs(y1 - y0), col);
            if (type >= 3) {
                Glyph f = flagGlyph(type, up);
                c.glyph(f, sx - f.attachX() * s, y1 + f.attachY() * s, s, col);
            }
        }
    }

    private void playhead(float tick, float clipTop, float clipBottom) {
        int m = L.measureAtTick((int) Math.floor(tick));
        SysBox sy = L.sys[L.mb[m].system];
        if (!visible(sy, clipTop, clipBottom)) return;
        float hw = Glyph.NOTEHEAD_BLACK.right() * s;
        float x = ox + L.xOfTickF(sy.index, tick) + hw / 2f;
        float top = oy + sy.staffTop[0] - 1.5f * s;
        float bot = oy + sy.staffTop[L.staffCount - 1] + 5.5f * s;
        float w = 0.3f * s;
        c.rect(x - w / 2f, top, w, bot - top, th.playhead());
    }
}
