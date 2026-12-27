package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.sheet.KeySignature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 把 {@link Score} 的一个声部排成按小节组织的记谱元素（音乐上的决定都在这里做完，不含几何坐标）。
 *
 * <h2>小节</h2>
 * 小节数 = 能盖住全谱（所有声部）最后结束 tick 的小节数，且 ≥ minMeasures、≥ 1；所有声部一致。
 * 调号取小节起点处的值（小节中途换调按下一小节处理）。
 *
 * <h2>谱表与旋律线</h2>
 * 每行谱表一项（谱号见 {@link Clef#forStaff}）；旋律线按 {@code Part.voices} 顺序归到各自的谱表，
 * staff 越界的旋律线忽略。没有旋律线的谱表补一条 voiceIndex = -1 的全休止旋律线。
 *
 * <h2>事件 → 元素</h2>
 * <ul>
 *   <li>空隙补休止（{@link Durations#splitRest}，空小节 = 整小节休止）；显式 {@link RestEvent} 同样拆分。</li>
 *   <li>带连音的事件原样显示为一个元素（不拆）；时值取 notated，没有时按 duration × actual / normal 推出。
 *       若连音事件跨小节线（数据不合常规），退化为普通拆分并丢掉连音标记，以保证小节铺满。</li>
 *   <li>无连音、notated 与 duration 一致且不跨小节线 → 照用 notated（可有双/三附点）；否则 {@link Durations#splitNote}。</li>
 *   <li>重叠事件（校验器不允许，这里只为不抛异常）：先按 tick 稳定排序，前一个事件在后一个的起点处截断，
 *       截断后长度为 0 的丢掉；被截断的连音事件按普通音拆分。tick &lt; 0 或 duration ≤ 0 的事件忽略。</li>
 * </ul>
 *
 * <h2>延音线</h2>
 * 同一事件拆出的各片之间，每个音都连；事件最后一片上的音若 {@code NotePitch.tieNext} 且下一个事件紧接、含同音高，则连过去。
 *
 * <h2>变音记号（每小节、每行谱表，跨该谱表所有旋律线按时间顺序）</h2>
 * 记号状态以谱表位置（含八度）为键，初值为调号。符头的升降与当前状态不同时印出（回到调号音时印还原号；
 * 重升→升只印升号），并更新状态；同小节同位置再出现相同升降不再印；别的八度同字母各自独立。
 * 由延音线连过来的符头不印记号、也不改变状态（所以跨小节延音后，同小节后面的同音要重新印）。
 *
 * <h2>符杠</h2>
 * 同一旋律线、同一小节内，连续的八分及更短音符、且在同一拍内（起止不跨拍点）、连音组相同的连在一起；
 * 休止、四分及更长、跨拍都会打断；只有一个音的组不连（-1）。拍的划分见 {@link Meter}
 * （6/8 三个一组、7/8 = 2+2+3）。另外 x/4 单拍子里整段都是普通八分音符时合并：
 * 2/4、3/4 整小节一组，4/4 每半小节四个一组。
 *
 * <h2>符干</h2>
 * 该谱表在数据里有多条旋律线时：第一条朝上，其余朝下。否则按离中间线最远的符头定方向，
 * 上下等距时朝下；同一符杠组用全组的最高、最低符头统一决定。
 */
public final class Notator {
    private Notator() {
    }

    private record Ev(int index, Event event, int tick, int end) {
    }

    private static final class HeadDraft {
        int midi;
        Spelling spelling;
        int pos;
        Accidental shown = Accidental.NONE;
        boolean tieTo;
        boolean tieFrom;
    }

    private static final class Draft {
        Element.Kind kind;
        int tick;
        int duration;
        NotatedValue value;
        Tuplet tuplet;
        boolean wholeBar;
        final List<HeadDraft> heads = new ArrayList<>();
        int beam = -1;
        boolean stemUp;
        int source;
        int piece;

        int end() {
            return tick + duration;
        }
    }

    private record HeadRef(int tick, int voiceOrder, HeadDraft head) {
    }

    /** 记谱上下文（一个声部、一行谱表）。 */
    private static final class Ctx {
        TimeSigMap ts;
        int[] measureStart;
        int[] fifths;
        int count;
        int total;
        Clef clef;
    }

    /**
     * 排一个声部。
     *
     * @param score       乐谱（应通过 {@link Score#validate()}；未通过时也尽量不抛异常）
     * @param partIndex   声部下标
     * @param minMeasures 至少显示的小节数
     * @throws IllegalArgumentException partIndex 越界
     */
    public static NotatedPart notate(Score score, int partIndex, int minMeasures) {
        Objects.requireNonNull(score, "score");
        if (partIndex < 0 || partIndex >= score.parts().size()) {
            throw new IllegalArgumentException("part index out of range: " + partIndex);
        }
        Part part = score.parts().get(partIndex);
        TimeSigMap ts = score.timeSigs();
        int end = 0;
        for (Part p : score.parts()) {
            for (Voice v : p.voices()) {
                for (Ev e : sanitize(v)) end = Math.max(end, e.end);
            }
        }
        int count = end > 0 ? ts.measureAt(end - 1) + 1 : 0;
        // 有弱起时至少显示弱起小节 + 一个整小节（空谱也能放第一个整小节的音）
        count = Math.max(count, Math.max(minMeasures, ts.hasPickup() ? 2 : 1));

        Ctx ctx = new Ctx();
        ctx.ts = ts;
        ctx.count = count;
        ctx.total = ts.measureStartTick(count);
        ctx.measureStart = new int[count];
        ctx.fifths = new int[count];
        for (int m = 0; m < count; m++) {
            ctx.measureStart[m] = ts.measureStartTick(m);
            ctx.fifths[m] = score.keySigs().fifthsAt(ctx.measureStart[m]);
        }

        StaffType st = part.staffType();
        int nStaves = st.staffCount();
        List<List<Integer>> staffVoices = new ArrayList<>();
        for (int s = 0; s < nStaves; s++) staffVoices.add(new ArrayList<>());
        for (int vi = 0; vi < part.voices().size(); vi++) {
            int s = part.voices().get(vi).staff();
            if (s >= 0 && s < nStaves) staffVoices.get(s).add(vi);
        }

        // drafts[staff][voiceOrder][measure]
        List<List<List<List<Draft>>>> drafts = new ArrayList<>();
        List<List<Integer>> voiceIds = new ArrayList<>();
        for (int s = 0; s < nStaves; s++) {
            Ctx c = copyWithClef(ctx, Clef.forStaff(st, s));
            List<List<List<Draft>>> perVoice = new ArrayList<>();
            List<Integer> ids = new ArrayList<>();
            if (staffVoices.get(s).isEmpty()) {
                perVoice.add(buildVoice(List.of(), c));
                ids.add(-1);
            } else {
                for (int vi : staffVoices.get(s)) {
                    perVoice.add(buildVoice(sanitize(part.voices().get(vi)), c));
                    ids.add(vi);
                }
            }
            drafts.add(perVoice);
            voiceIds.add(ids);
        }

        List<NotatedMeasure> measures = new ArrayList<>(count);
        TimeSigMap.Change prevTs = null;
        for (int m = 0; m < count; m++) {
            TimeSigMap.Change tc = ts.changeAtMeasure(m);
            Meter meter = Meter.of(tc);
            List<NotatedStaff> staves = new ArrayList<>(nStaves);
            for (int s = 0; s < nStaves; s++) {
                List<List<List<Draft>>> perVoice = drafts.get(s);
                accidentals(perVoice, m, ctx.fifths[m]);
                boolean multi = staffVoices.get(s).size() > 1;
                List<NotatedVoice> nv = new ArrayList<>();
                for (int vo = 0; vo < perVoice.size(); vo++) {
                    List<Draft> ds = perVoice.get(vo).get(m);
                    beams(ds, meter, ts.metricStartTick(m));
                    stems(ds, multi ? (vo == 0 ? 1 : -1) : 0);
                    List<Element> els = new ArrayList<>(ds.size());
                    for (Draft d : ds) els.add(toElement(d));
                    nv.add(new NotatedVoice(voiceIds.get(s).get(vo), els));
                }
                staves.add(new NotatedStaff(s, Clef.forStaff(st, s), nv));
            }
            boolean showTs = m == 0 || tc.num() != prevTs.num() || tc.den() != prevTs.den();
            boolean showKs = m == 0 || ctx.fifths[m] != ctx.fifths[m - 1];
            boolean pickupBar = ts.hasPickup() && m == 0;
            int number = pickupBar ? 0 : (ts.hasPickup() ? m : m + 1);
            measures.add(new NotatedMeasure(m, number, pickupBar, ctx.measureStart[m], ts.barTicks(m),
                    ts.metricStartTick(m), tc.num(), tc.den(), ctx.fifths[m], showTs, showKs, staves));
            prevTs = tc;
        }
        return new NotatedPart(partIndex, st, measures);
    }

    private static Ctx copyWithClef(Ctx c, Clef clef) {
        Ctx n = new Ctx();
        n.ts = c.ts;
        n.measureStart = c.measureStart;
        n.fifths = c.fifths;
        n.count = c.count;
        n.total = c.total;
        n.clef = clef;
        return n;
    }

    /** 去掉非法事件、排序、截断重叠（见类说明）。 */
    private static List<Ev> sanitize(Voice v) {
        List<Ev> list = new ArrayList<>();
        for (int i = 0; i < v.events().size(); i++) {
            Event e = v.events().get(i);
            if (e == null || e.duration() <= 0 || e.tick() < 0) continue;
            list.add(new Ev(i, e, e.tick(), e.tick() + e.duration()));
        }
        list.sort(Comparator.comparingInt(Ev::tick));
        List<Ev> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Ev cur = list.get(i);
            int end = cur.end;
            if (i + 1 < list.size()) end = Math.min(end, list.get(i + 1).tick);
            if (end > cur.tick) out.add(new Ev(cur.index, cur.event, cur.tick, end));
        }
        return out;
    }

    /** 一条旋律线 → 每小节的草稿元素。 */
    private static List<List<Draft>> buildVoice(List<Ev> evs, Ctx c) {
        List<Draft> all = new ArrayList<>();
        int cursor = 0;
        for (int k = 0; k < evs.size(); k++) {
            Ev ev = evs.get(k);
            if (ev.tick > cursor) addRests(cursor, ev.tick, c, all);
            addEvent(evs, k, c, all);
            cursor = ev.end;
        }
        if (cursor < c.total) addRests(cursor, c.total, c, all);
        List<List<Draft>> perMeasure = new ArrayList<>(c.count);
        for (int m = 0; m < c.count; m++) perMeasure.add(new ArrayList<>());
        for (Draft d : all) {
            int m = c.ts.measureAt(d.tick);
            if (m >= 0 && m < c.count) perMeasure.get(m).add(d);
        }
        return perMeasure;
    }

    private static void addRests(int a, int b, Ctx c, List<Draft> out) {
        List<Durations.Piece> ps = Durations.splitRest(a, b, c.ts);
        for (int i = 0; i < ps.size(); i++) {
            Durations.Piece p = ps.get(i);
            Draft d = new Draft();
            d.kind = Element.Kind.REST;
            d.tick = p.tick();
            d.duration = p.duration();
            d.value = p.value();
            d.wholeBar = p.wholeBarRest();
            d.source = -1;
            d.piece = i;
            out.add(d);
        }
    }

    private static void addEvent(List<Ev> evs, int k, Ctx c, List<Draft> out) {
        Ev ev = evs.get(k);
        Event e = ev.event;
        int dur = ev.end - ev.tick;
        boolean truncated = ev.end != e.endTick();
        boolean single = c.ts.measureAt(ev.tick) == c.ts.measureAt(ev.end - 1);
        boolean rest = e instanceof RestEvent;
        List<Durations.Piece> pieces;
        Tuplet tup = null;
        if (e.tuplet() != null && single && !truncated) {
            pieces = List.of(new Durations.Piece(ev.tick, dur, tupletValue(e, dur)));
            tup = e.tuplet();
        } else if (e.tuplet() == null && e.notated() != null && single && e.notated().nominalTicks() == dur) {
            pieces = List.of(new Durations.Piece(ev.tick, dur, e.notated()));
        } else {
            pieces = rest ? Durations.splitRest(ev.tick, ev.end, c.ts) : Durations.splitNote(ev.tick, ev.end, c.ts);
        }
        Ev prev = k > 0 ? evs.get(k - 1) : null;
        Ev next = k + 1 < evs.size() ? evs.get(k + 1) : null;
        for (int i = 0; i < pieces.size(); i++) {
            Durations.Piece p = pieces.get(i);
            Draft d = new Draft();
            d.kind = rest ? Element.Kind.REST : Element.Kind.NOTE;
            d.tick = p.tick();
            d.duration = p.duration();
            d.value = p.value();
            d.tuplet = tup;
            d.source = ev.index;
            d.piece = i;
            int m = c.ts.measureAt(p.tick());
            if (rest) {
                d.wholeBar = p.wholeBarRest() || (tup == null && m >= 0 && m < c.count
                        && p.tick() == c.measureStart[m] && p.duration() == c.ts.changeAtMeasure(m).measureTicks());
            } else {
                int fifths = m >= 0 && m < c.count ? c.fifths[m] : 0;
                List<NotePitch> pitches = new ArrayList<>(((ChordEvent) e).pitches());
                pitches.sort(Comparator.comparingInt(NotePitch::midi));
                for (NotePitch np : pitches) {
                    HeadDraft h = new HeadDraft();
                    h.midi = np.midi();
                    Spelling sp = np.spelling();
                    h.spelling = sp != null && sp.matches(np.midi()) ? sp : Spelling.auto(np.midi(), fifths);
                    h.pos = StaffPitch.positionOf(h.spelling, h.midi, c.clef);
                    h.tieFrom = i > 0 || tiedFrom(prev, ev, np.midi());
                    h.tieTo = i < pieces.size() - 1 || tiesTo(np, ev, next);
                    d.heads.add(h);
                }
            }
            out.add(d);
        }
    }

    private static boolean tiedFrom(Ev prev, Ev cur, int midi) {
        if (prev == null || prev.end != cur.tick || !(prev.event instanceof ChordEvent pc)) return false;
        for (NotePitch p : pc.pitches()) if (p.midi() == midi && p.tieNext()) return true;
        return false;
    }

    private static boolean tiesTo(NotePitch np, Ev cur, Ev next) {
        return np.tieNext() && next != null && next.tick == cur.end
                && next.event instanceof ChordEvent nc && nc.contains(np.midi());
    }

    private static NotatedValue tupletValue(Event e, int dur) {
        NotatedValue n = e.notated();
        if (n != null && n.nominalTicks() > 0) return n;
        Tuplet t = e.tuplet();
        long nominal = dur;
        if (t.actual() > 0 && t.normal() > 0) nominal = (long) dur * t.actual() / t.normal();
        int nom = (int) Math.min(Integer.MAX_VALUE, nominal);
        NotatedValue v = Durations.valueOf(nom);
        return v != null ? v : Durations.valueAtMost(nom);
    }

    /** 一行谱表、一个小节的变音记号（跨旋律线）。 */
    private static void accidentals(List<List<List<Draft>>> perVoice, int m, int fifths) {
        List<HeadRef> refs = new ArrayList<>();
        for (int vo = 0; vo < perVoice.size(); vo++) {
            for (Draft d : perVoice.get(vo).get(m)) {
                for (HeadDraft h : d.heads) refs.add(new HeadRef(d.tick, vo, h));
            }
        }
        refs.sort(Comparator.comparingInt(HeadRef::tick).thenComparingInt(HeadRef::voiceOrder));
        KeySignature key = new KeySignature(fifths);
        Map<Integer, Integer> state = new HashMap<>();
        for (HeadRef r : refs) {
            HeadDraft h = r.head;
            h.shown = Accidental.NONE;
            if (h.tieFrom) continue;
            int alter = h.spelling.alter();
            Integer cur = state.get(h.pos);
            int current = cur != null ? cur : key.alterOf(h.spelling.step());
            if (alter != current) {
                h.shown = Accidental.forAlter(alter);
                state.put(h.pos, alter);
            }
        }
    }

    /** 符杠分组（见类说明）。 */
    private static void beams(List<Draft> ds, Meter meter, int measureStart) {
        int group = -1;
        boolean prevBeamable = false;
        int prevBeat = Integer.MIN_VALUE;
        Tuplet prevTup = null;
        for (Draft d : ds) {
            int rel = d.tick - measureStart;
            int bi = meter.beatIndexAt(rel);
            boolean beamable = d.kind == Element.Kind.NOTE && d.value.type() >= NotatedValue.EIGHTH
                    && meter.beatIndexAt(d.end() - measureStart - 1) == bi;
            if (beamable) {
                if (!(prevBeamable && prevBeat == bi && sameTuplet(prevTup, d.tuplet))) group++;
                d.beam = group;
            } else {
                d.beam = -1;
            }
            prevBeamable = beamable;
            prevBeat = bi;
            prevTup = d.tuplet;
        }
        if (meter.den() == 4 && meter.isSimple() && meter.num() >= 2 && meter.num() <= 4) {
            int bar = meter.measureTicks();
            int[][] spans = meter.num() == 4 ? new int[][]{{0, bar / 2}, {bar / 2, bar}} : new int[][]{{0, bar}};
            for (int[] sp : spans) {
                List<Draft> in = new ArrayList<>();
                boolean ok = true;
                for (Draft d : ds) {
                    int rel = d.tick - measureStart;
                    if (rel < sp[0] || rel >= sp[1]) continue;
                    in.add(d);
                    ok &= d.kind == Element.Kind.NOTE && d.tuplet == null && d.duration == Score.PPQ / 2
                            && d.value.type() == NotatedValue.EIGHTH && d.value.dots() == 0;
                }
                if (ok && in.size() * (Score.PPQ / 2) == sp[1] - sp[0]) {
                    group++;
                    for (Draft d : in) d.beam = group;
                }
            }
        }
        // 去掉单音组并按出现顺序重新编号
        Map<Integer, Integer> size = new HashMap<>();
        for (Draft d : ds) if (d.beam >= 0) size.merge(d.beam, 1, Integer::sum);
        Map<Integer, Integer> remap = new HashMap<>();
        int next = 0;
        for (Draft d : ds) {
            if (d.beam < 0) continue;
            if (size.get(d.beam) < 2) {
                d.beam = -1;
                continue;
            }
            Integer r = remap.get(d.beam);
            if (r == null) {
                r = next++;
                remap.put(d.beam, r);
            }
            d.beam = r;
        }
    }

    private static boolean sameTuplet(Tuplet a, Tuplet b) {
        if (a == null || b == null) return a == b;
        return a.groupId() == b.groupId();
    }

    /**
     * 符干方向。
     *
     * @param forced 1 = 全部朝上，-1 = 全部朝下，0 = 按规则
     */
    private static void stems(List<Draft> ds, int forced) {
        Map<Integer, int[]> range = new HashMap<>();
        for (Draft d : ds) {
            if (d.beam < 0) continue;
            int[] r = range.computeIfAbsent(d.beam, k -> new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE});
            for (HeadDraft h : d.heads) {
                r[0] = Math.min(r[0], h.pos);
                r[1] = Math.max(r[1], h.pos);
            }
        }
        for (Draft d : ds) {
            if (d.kind != Element.Kind.NOTE || d.heads.isEmpty()) {
                d.stemUp = false;
                continue;
            }
            if (forced != 0) {
                d.stemUp = forced > 0;
                continue;
            }
            int min, max;
            if (d.beam >= 0) {
                int[] r = range.get(d.beam);
                min = r[0];
                max = r[1];
            } else {
                min = d.heads.get(0).pos;
                max = d.heads.get(0).pos;
                for (HeadDraft h : d.heads) {
                    min = Math.min(min, h.pos);
                    max = Math.max(max, h.pos);
                }
            }
            d.stemUp = stemUp(min, max);
        }
    }

    /** 由最低、最高谱表位置决定符干：离中间线更远的一端在下方时朝上；等距朝下。 */
    public static boolean stemUp(int minPos, int maxPos) {
        return (Clef.MIDDLE_LINE - minPos) > (maxPos - Clef.MIDDLE_LINE);
    }

    private static Element toElement(Draft d) {
        List<Head> heads = new ArrayList<>(d.heads.size());
        for (HeadDraft h : d.heads) {
            heads.add(new Head(h.midi, h.spelling, h.pos, h.shown, h.tieTo, h.tieFrom));
        }
        return new Element(d.kind, d.tick, d.duration, d.value, d.tuplet, d.wholeBar, heads, d.beam, d.stemUp,
                d.source, d.piece);
    }
}
