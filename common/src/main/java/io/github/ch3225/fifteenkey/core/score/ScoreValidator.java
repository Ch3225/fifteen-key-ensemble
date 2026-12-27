package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@link Score#validate()} 的实现。问题文本为英文诊断信息，格式 "part i voice j event k @tick: ..."。 */
final class ScoreValidator {
    private ScoreValidator() {
    }

    static List<String> validate(Score score) {
        List<String> out = new ArrayList<>();
        if (score.meta().version() < 0) out.add("meta: negative version " + score.meta().version());
        for (int pi = 0; pi < score.parts().size(); pi++) {
            part("part " + pi, score.parts().get(pi), out);
        }
        return out;
    }

    private static void part(String where, Part p, List<String> out) {
        if (p.defaultInstrument() < 0) out.add(where + ": invalid default instrument " + p.defaultInstrument());
        int staves = p.staffType().staffCount();
        int[] perStaff = new int[staves];
        for (int vi = 0; vi < p.voices().size(); vi++) {
            Voice v = p.voices().get(vi);
            String vw = where + " voice " + vi;
            if (v.staff() < 0 || v.staff() >= staves) {
                out.add(vw + ": invalid staff " + v.staff() + " for " + p.staffType());
            } else {
                perStaff[v.staff()]++;
            }
            voice(vw, v, out);
        }
        for (int s = 0; s < staves; s++) {
            if (perStaff[s] > Part.MAX_VOICES_PER_STAFF) {
                out.add(where + ": " + perStaff[s] + " voices on staff " + s
                        + " (max " + Part.MAX_VOICES_PER_STAFF + ")");
            }
        }
        for (DynamicMark d : p.dynamics()) {
            if (d.tick() < 0) out.add(where + ": dynamic " + d.level() + " at negative tick " + d.tick());
        }
        for (Hairpin h : p.hairpins()) {
            if (h.tick() < 0 || h.endTick() <= h.tick()) {
                out.add(where + ": invalid hairpin " + h.tick() + ".." + h.endTick());
            }
        }
    }

    private static void voice(String where, Voice v, List<String> out) {
        List<Event> ev = v.events();
        int prevTick = Integer.MIN_VALUE;
        long maxEnd = Long.MIN_VALUE;
        for (int i = 0; i < ev.size(); i++) {
            Event e = ev.get(i);
            String ew = where + " event " + i + " @" + e.tick();
            if (e.tick() < 0) out.add(ew + ": negative tick");
            if (e.duration() <= 0) out.add(ew + ": non-positive duration " + e.duration());
            if (e.tick() < prevTick) {
                out.add(ew + ": events not sorted by tick");
            } else if (e.tick() < maxEnd) {
                out.add(ew + ": overlaps previous event (which ends at " + maxEnd + ")");
            }
            prevTick = e.tick();
            maxEnd = Math.max(maxEnd, (long) e.tick() + Math.max(0, e.duration()));
            tupletAndNotated(ew, e, out);
            if (e instanceof ChordEvent c) chord(ew, c, i + 1 < ev.size() ? ev.get(i + 1) : null, out);
        }
    }

    private static void tupletAndNotated(String ew, Event e, List<String> out) {
        Tuplet t = e.tuplet();
        boolean tupletOk = true;
        if (t != null && (t.actual() < 1 || t.normal() < 1 || t.groupId() < 0)) {
            out.add(ew + ": invalid tuplet " + t.actual() + ":" + t.normal() + " group " + t.groupId());
            tupletOk = false;
        }
        NotatedValue n = e.notated();
        if (n == null) return;
        if (!n.isValid()) {
            out.add(ew + ": invalid notated value type " + n.type() + " dots " + n.dots());
            return;
        }
        int nominal = n.nominalTicks();
        if (nominal < 0) {
            out.add(ew + ": notated value type " + n.type() + " dots " + n.dots() + " is not a whole number of ticks");
            return;
        }
        if (!tupletOk) return;
        long lhs = (long) nominal * (t == null ? 1 : t.normal());
        long rhs = (long) e.duration() * (t == null ? 1 : t.actual());
        if (lhs != rhs) {
            out.add(ew + ": notated value (" + nominal + " ticks"
                    + (t == null ? "" : ", tuplet " + t.actual() + ":" + t.normal())
                    + ") does not match duration " + e.duration());
        }
    }

    private static void chord(String ew, ChordEvent c, Event next, List<String> out) {
        if (c.velocity() < 0 || c.velocity() > 127) out.add(ew + ": velocity out of range " + c.velocity());
        Set<Integer> seen = new HashSet<>();
        for (NotePitch p : c.pitches()) {
            int m = p.midi();
            if (m < 0 || m > 127) out.add(ew + ": pitch out of range " + m);
            if (!seen.add(m)) out.add(ew + ": duplicate pitch " + m);
            Spelling s = p.spelling();
            if (s != null) {
                if (!s.isValid()) {
                    out.add(ew + ": invalid spelling step " + s.step() + " alter " + s.alter());
                } else if (!s.matches(m)) {
                    out.add(ew + ": spelling step " + s.step() + " alter " + s.alter() + " does not match pitch " + m);
                }
            }
            Glissando g = p.gliss();
            if (g != null && (g.targetMidi() < 0 || g.targetMidi() > 127)) {
                out.add(ew + ": glissando target out of range " + g.targetMidi());
            }
            if (p.tieNext() && !(next instanceof ChordEvent nc && nc.tick() == c.endTick() && nc.contains(m))) {
                out.add(ew + ": tie on pitch " + m + " has no matching note right after");
            }
        }
    }
}
