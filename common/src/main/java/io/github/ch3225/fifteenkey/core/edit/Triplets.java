package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 三连音（决策 #34）：三个音占两个同类音的时间。
 *
 * <p>一组三连音在乐谱里总是完整的：组里没有音的位置存成带连音标记的 {@link RestEvent}（别处的空隙不存，见 {@link ScoreOps}）。
 * 一个音都不剩时整组去掉，变回普通的空隙。普通音符盖到组的任何一部分上，整组一起换掉（{@link ScoreOps#clear}）。</p>
 */
public final class Triplets {
    private static final int ACTUAL = 3;
    private static final int NORMAL = 2;

    /**
     * 三连音里的一个位置。
     *
     * @param start 这一组的起点；end 终点
     * @param tick  这个位置的起点
     * @param value 记谱时值（没有附点）
     */
    public record Slot(int start, int end, int tick, NotatedValue value) {
        public int duration() {
            return ticks(value);
        }

        Slot shifted(int delta) {
            return new Slot(start + delta, end + delta, tick + delta, value);
        }
    }

    /** 连着的一组连音事件：下标 first..last，时间 [start, end)。 */
    record Group(int first, int last, int start, int end) {
    }

    private Triplets() {
    }

    /** 这种时值的三连音里一个音多长；不能写成三连音（全音符、有附点、短于三十二分）时 −1。 */
    public static int ticks(NotatedValue v) {
        return v == null || v.dots() != 0 || v.type() < NotatedValue.HALF || v.type() > NotatedValue.THIRTY_SECOND
                ? -1 : v.nominalTicks() * NORMAL / ACTUAL;
    }

    // ======================================================================
    // 能放在哪
    // ======================================================================

    /**
     * 第 measure 小节里能放这种时值的三连音位置，按时间排。
     *
     * <p>已有的三连音：里面已经有这种时值的音就直接能放（不用打开三连音开关，和周围的音写法一致）；
     * 开关打开时，凡是能整除的都能放。开关打开时，其余地方从小节开头起一组接一组地排新的组，
     * 最后不够一组时靠小节末尾放。</p>
     *
     * @param events 这一行谱表的旋律线上的事件
     * @param on     三连音开关
     */
    public static List<Slot> slots(TimeSigMap ts, int measure, List<Event> events, NotatedValue value, boolean on) {
        List<Slot> out = new ArrayList<>();
        int d = ticks(value);
        if (d < 0) {
            return out;
        }
        int from = ts.measureStartTick(measure);
        int to = ts.measureStartTick(measure + 1);
        List<Group> used = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            Group g = groupOf(events, i);
            if (g == null) {
                continue;
            }
            i = g.last;
            int span = g.end - g.start;
            if (g.start >= from && g.end <= to && isTriplet(events.get(g.first)) && span % d == 0 && d < span
                    && (on || hasValue(events, g, value))) {
                used.add(g);
                addSlots(out, g.start, g.end, g.start, g.end, value);
            }
        }
        if (on) {
            int step = value.nominalTicks();
            int span = step * NORMAL;
            int origin = ts.metricStartTick(measure);
            int done = from;
            for (int s = from + Math.floorMod(origin - from, span); s + span <= to; s += span) {
                if (done == from && s > from && s - span < from && from + span <= to) { // 弱起小节开头不够一组
                    addFree(out, used, from, from + span, from, s, value);
                }
                addFree(out, used, s, s + span, s, s + span, value);
                done = s + span;
            }
            if (done < to && to - span >= from && Math.floorMod(to - span - origin, step) == 0) {
                addFree(out, used, to - span, to, done, to, value);
            }
        }
        out.sort(Comparator.comparingInt(Slot::tick));
        return out;
    }

    /** 新的一组 [s, e)，只列出落在 [from, to) 里的位置；和还能接着用的组重叠时不列。 */
    private static void addFree(List<Slot> out, List<Group> used, int s, int e, int from, int to, NotatedValue v) {
        for (Group g : used) {
            if (g.start < e && g.end > s) {
                return;
            }
        }
        addSlots(out, s, e, from, to, v);
    }

    private static void addSlots(List<Slot> out, int s, int e, int from, int to, NotatedValue v) {
        for (int t = s; t < e; t += ticks(v)) {
            if (t >= from && t < to) {
                out.add(new Slot(s, e, t, v));
            }
        }
    }

    /** tick 严格在某一组连音里面（不算组的起点）。 */
    public static boolean inside(List<Event> events, int tick) {
        Group g = groupAt(events, tick);
        return g != null && tick > g.start;
    }

    // ======================================================================
    // 已有的组
    // ======================================================================

    /** 第 i 个事件所在的一组；不是连音时 null。 */
    static Group groupOf(List<Event> events, int i) {
        Tuplet t = events.get(i).tuplet();
        if (t == null) {
            return null;
        }
        int a = i;
        int b = i;
        while (a > 0 && t.equals(events.get(a - 1).tuplet())) {
            a--;
        }
        while (b + 1 < events.size() && t.equals(events.get(b + 1).tuplet())) {
            b++;
        }
        return new Group(a, b, events.get(a).tick(), events.get(b).endTick());
    }

    /** 盖住 tick 的那一组。 */
    static Group groupAt(List<Event> events, int tick) {
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            if (e.tuplet() != null && e.tick() <= tick && tick < e.endTick()) {
                return groupOf(events, i);
            }
        }
        return null;
    }

    static boolean isTriplet(Event e) {
        return e.tuplet() != null && e.tuplet().actual() == ACTUAL && e.tuplet().normal() == NORMAL;
    }

    private static boolean hasValue(List<Event> events, Group g, NotatedValue v) {
        for (int i = g.first; i <= g.last; i++) {
            if (events.get(i).duration() == ticks(v)) {
                return true;
            }
        }
        return false;
    }

    /** 第 i 个事件（三连音里的音）的位置；写不成 {@link Slot} 时 null。 */
    static Slot slotOf(List<Event> events, int i) {
        Event e = events.get(i);
        if (!isTriplet(e)) {
            return null;
        }
        Group g = groupOf(events, i);
        for (int type = NotatedValue.HALF; type <= NotatedValue.THIRTY_SECOND; type++) {
            NotatedValue v = new NotatedValue(type, 0);
            if (ticks(v) == e.duration() && (e.tick() - g.start) % ticks(v) == 0 && (g.end - g.start) % ticks(v) == 0) {
                return new Slot(g.start, g.end, e.tick(), v);
            }
        }
        return null;
    }

    /** 有没有哪一组连音跨过小节线。 */
    static boolean crossesBar(Score s, TimeSigMap ts) {
        for (Part p : s.parts()) {
            for (Voice v : p.voices()) {
                for (int i = 0; i < v.events().size(); i++) {
                    Group g = groupOf(v.events(), i);
                    if (g != null) {
                        i = g.last;
                        if (ts.measureAt(g.start) != ts.measureAt(g.end - 1)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    // ======================================================================
    // 改
    // ======================================================================

    /**
     * 在 slot 放一个音（np = null 时放休止）。那里已有同样长的音时加成和弦；没有这一组就新建，
     * 原来从组的起点开始的普通音留下来当组里的第一个音。没有改动时返回 events 本身。
     */
    static List<Event> put(List<Event> events, Slot slot, NotePitch np, int velocity) {
        int d = slot.duration();
        Group g = groupAt(events, slot.start());
        boolean exists = g != null && g.start == slot.start() && g.end == slot.end() && isTriplet(events.get(g.first));
        Tuplet t = exists ? events.get(g.first).tuplet() : new Tuplet(ACTUAL, NORMAL, nextId(events));
        List<ChordEvent> notes = new ArrayList<>();
        for (Event e : exists ? events.subList(g.first, g.last + 1) : events) {
            if (!(e instanceof ChordEvent c)) {
                continue;
            }
            if (exists) {
                notes.add(c);
            } else if (c.tick() == slot.start() && c.tuplet() == null) {
                notes.add(new ChordEvent(c.tick(), d, c.pitches(), c.velocity(), t, slot.value()));
            }
        }
        ChordEvent same = null;
        for (ChordEvent c : notes) {
            same = c.tick() == slot.tick() && c.duration() == d ? c : same;
        }
        if (np != null && same != null && exists) {
            if (same.contains(np.midi())) {
                return events;
            }
            notes.set(notes.indexOf(same), new ChordEvent(same.tick(), d, ScoreOps.insertSorted(same.pitches(), np),
                    same.velocity(), t, same.notated()));
        } else {
            notes.removeIf(c -> c.tick() < slot.tick() + d && c.endTick() > slot.tick());
            if (np != null) {
                notes.add(new ChordEvent(slot.tick(), d, List.of(np), velocity, t, slot.value()));
            }
        }
        List<Event> out = ScoreOps.clear(events, slot.start(), slot.end());
        if (!notes.isEmpty()) {
            notes.sort(Comparator.comparingInt(ChordEvent::tick));
            int at = slot.start();
            for (ChordEvent c : notes) {
                rests(out, slot, at, c.tick(), t);
                ScoreOps.insertEvent(out, c);
                at = c.endTick();
            }
            rests(out, slot, at, slot.end(), t);
        }
        return out;
    }

    /** 用组里的休止填满 [a, b)，每个不超过组的三分之一。 */
    private static void rests(List<Event> out, Slot slot, int a, int b, Tuplet t) {
        while (a < b) {
            NotatedValue fit = null;
            for (int type = NotatedValue.THIRTY_SECOND; type >= NotatedValue.HALF; type--) {
                NotatedValue v = new NotatedValue(type, 0);
                int d = ticks(v);
                if (d * ACTUAL <= slot.end() - slot.start() && (a - slot.start()) % d == 0 && a + d <= b) {
                    fit = v;
                }
            }
            if (fit == null) {
                return;
            }
            ScoreOps.insertEvent(out, new RestEvent(a, ticks(fit), t, fit));
            a += ticks(fit);
        }
    }

    /** 去掉第 i 个事件：在一组连音里时换成同样长的休止，整组都没有音了就整组去掉。 */
    static List<Event> remove(List<Event> events, int i) {
        List<Event> out = new ArrayList<>(events);
        Event e = events.get(i);
        Group g = groupOf(events, i);
        if (g == null) {
            out.remove(i);
            return out;
        }
        out.set(i, new RestEvent(e.tick(), e.duration(), e.tuplet(), e.notated()));
        List<Event> group = out.subList(g.first, g.last + 1);
        if (group.stream().noneMatch(x -> x instanceof ChordEvent)) {
            group.clear();
        }
        return out;
    }

    private static int nextId(List<Event> events) {
        int id = 0;
        for (Event e : events) {
            id = e.tuplet() == null ? id : Math.max(id, e.tuplet().groupId() + 1);
        }
        return id;
    }
}
