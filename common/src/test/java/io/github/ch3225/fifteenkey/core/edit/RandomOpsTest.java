package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static org.junit.jupiter.api.Assertions.*;

/** 随机操作序列：每步都合法、可编解码往返、可记谱；撤销全部回到起点，重做全部回到终点。 */
class RandomOpsTest {
    private static final int ROUNDS = 16;
    private static final int STEPS = 190; // < HISTORY_LIMIT，保证每轮都能撤销到底

    private static Score initial() {
        ChordEvent hinted = new ChordEvent(1440, 480, List.of(NotePitch.of(67)), 90, null,
                new NotatedValue(NotatedValue.QUARTER, 0));
        Voice upper = voice(0, tied(0, 480, 60), c(480, 480, 60, 64), RestEvent.of(960, 480), hinted);
        Tuplet t = new Tuplet(3, 2, 0);
        NotatedValue e8 = new NotatedValue(NotatedValue.EIGHTH, 0);
        Voice lower = new Voice(1, List.of(
                new ChordEvent(0, 160, List.of(NotePitch.of(48)), 100, t, e8),
                new ChordEvent(160, 160, List.of(NotePitch.of(50)), 100, t, e8),
                new ChordEvent(320, 160, List.of(NotePitch.of(52)), 100, t, e8),
                c(480, BAR, 43)));
        Voice second = voice(0, c(0, BAR, 55));
        Part grand = new Part("piano", 2, StaffType.GRAND, List.of(upper, lower, second));
        Part mel = treble(spelled(0, 480, 70, new Spelling(6, -1)), spelled(480, 960, 66, new Spelling(3, 1)));
        return ok(score(-2, grand, mel));
    }

    @Test
    void randomSequenceStaysValidAndUndoesCompletely() {
        Random rnd = new Random(20261213L);
        Score start = initial();
        Score cur = start;
        int changed = 0;
        int refused = 0;
        for (int round = 0; round < ROUNDS; round++) {
            EditSession es = new EditSession(cur);
            List<Score> trail = new ArrayList<>();
            trail.add(cur);
            for (int i = 0; i < STEPS; i++) {
                try {
                    if (es.apply(s -> randomOp(rnd, s))) {
                        trail.add(es.score());
                        changed++;
                    }
                } catch (EditException e) {
                    assertTrue(e.messageKey().startsWith("fifteen_key_ensemble.editor.error."), e.messageKey());
                    refused++;
                }
                Score s = es.score();
                String where = "round " + round + " step " + i;
                assertEquals(List.of(), s.validate(), where);
                assertEquals(s, io.github.ch3225.fifteenkey.core.score.ScoreCodec.decode(
                        io.github.ch3225.fifteenkey.core.score.ScoreCodec.encode(s)), where);
                assertTripletsComplete(s, where);
                if (i % 5 == 0) {
                    for (int p = 0; p < s.parts().size(); p++) assertNotNull(Notator.notate(s, p, 1), where);
                }
            }
            Score end = es.score();
            for (int k = trail.size() - 1; k > 0; k--) {
                assertSame(trail.get(k), es.score());
                assertTrue(es.undo());
            }
            assertSame(trail.get(0), es.score());
            assertFalse(es.canUndo());
            assertFalse(es.isDirty());
            while (es.redo()) {
                // 重做到底
            }
            assertSame(end, es.score());
            cur = end;
        }
        assertTrue(changed > ROUNDS * STEPS / 2, "most ops change something: " + changed);
        assertTrue(refused > 50, "refusals exercised: " + refused);
    }

    /** 每组三连音都是完整的：至少有一个音，紧紧接着，总长是普通时值，不跨小节线。 */
    private static void assertTripletsComplete(Score s, String where) {
        for (Part p : s.parts()) {
            for (Voice v : p.voices()) {
                for (int i = 0; i < v.events().size(); i++) {
                    Triplets.Group g = Triplets.groupOf(v.events(), i);
                    if (g == null) continue;
                    i = g.last();
                    int at = g.start();
                    boolean note = false;
                    for (Event e : v.events().subList(g.first(), g.last() + 1)) {
                        assertEquals(at, e.tick(), where);
                        at = e.endTick();
                        note |= e instanceof ChordEvent;
                    }
                    assertTrue(note, where);
                    int span = g.end() - g.start();
                    assertEquals(1, Integer.bitCount(span / 60), where + " span " + span);
                    assertEquals(s.timeSigs().measureAt(g.start()), s.timeSigs().measureAt(g.end() - 1), where);
                }
            }
        }
    }

    // ---------------- 随机操作 ----------------

    private static Score randomOp(Random r, Score s) {
        int np = s.parts().size();
        int part = r.nextInt(20) == 0 ? np : r.nextInt(np);
        int op = r.nextInt(35);
        switch (op) {
            case 0, 1, 2, 3, 4, 5, 6, 7 -> {
                return ScoreOps.putNote(s, part, r.nextInt(2), tick(r), value(r), midi(r), null, 1 + r.nextInt(127));
            }
            case 8 -> {
                int m = midi(r);
                Spelling sp = m >= 0 && m <= 127 ? ScoreOps.sharpSide(m) : null;
                return ScoreOps.putNote(s, part, r.nextInt(2), tick(r), value(r), m, sp, 100);
            }
            case 9 -> {
                return ScoreOps.putRest(s, part, r.nextInt(2), tick(r), value(r));
            }
            case 10, 11 -> {
                return ScoreOps.removeNote(s, note(r, s));
            }
            case 12 -> {
                return ScoreOps.removeEvent(s, event(r, s));
            }
            case 13 -> {
                return checkMoved(ScoreOps.movePitch(s, note(r, s), midi(r), null));
            }
            case 14, 15 -> {
                return checkMoved(ScoreOps.moveChromatic(s, note(r, s), r.nextInt(7) - 3));
            }
            case 16, 17 -> {
                return checkMoved(ScoreOps.moveDiatonic(s, note(r, s), r.nextInt(17) - 8));
            }
            case 18 -> {
                return checkMoved(ScoreOps.moveOctave(s, note(r, s), r.nextInt(5) - 2));
            }
            case 19, 20 -> {
                return ScoreOps.setDuration(s, event(r, s), value(r));
            }
            case 21 -> {
                if (np >= 5) return s;
                Part p = r.nextBoolean() ? EditorDefaults.emptyPart("n" + np) : treble(c(r.nextInt(8) * 240, 480, midi(r) & 127));
                return ScoreOps.addPart(s, r.nextInt(np + 2), p);
            }
            case 22 -> {
                return ScoreOps.removePart(s, part);
            }
            case 23 -> {
                return ScoreOps.movePart(s, part, r.nextInt(np));
            }
            case 24 -> {
                return ScoreOps.renamePart(s, part, r.nextBoolean() ? "x" + r.nextInt(3) : null);
            }
            case 25 -> {
                return ScoreOps.setInstrument(s, part, r.nextInt(12) - 1);
            }
            case 26 -> {
                return ScoreOps.setStaffType(s, part, StaffType.values()[r.nextInt(3)]);
            }
            case 27 -> {
                return ScoreOps.setKey(s, r.nextInt(17) - 8);
            }
            case 28 -> {
                return r.nextBoolean()
                        ? ScoreOps.setTimeSignature(s, r.nextInt(14), 1 << r.nextInt(6))
                        : ScoreOps.setTempo(s, 1900 + r.nextInt(28200));
            }
            case 29, 30, 31 -> {
                Triplets.Slot slot = slot(r, s, Math.min(part, np - 1), 0);
                return slot == null ? s : ScoreOps.putTripletNote(s, part, 0, slot, midi(r), null, 100);
            }
            case 32 -> {
                Triplets.Slot slot = slot(r, s, Math.min(part, np - 1), 0);
                return slot == null ? s : ScoreOps.putTripletRest(s, part, 0, slot);
            }
            case 33 -> {
                List<NoteRef> all = allNotes(s).stream().filter(n -> n.part() == 0).toList();
                if (all.isEmpty()) return s;
                int from = r.nextInt(all.size());
                GroupOps.Clip clip = GroupOps.copy(s, all.subList(from, Math.min(all.size(), from + 1 + r.nextInt(5))));
                return GroupOps.paste(s, part, tick(r), clip).score();
            }
            default -> {
                return ScoreOps.setTitle(s, r.nextBoolean() ? "t" + r.nextInt(3) : null);
            }
        }
    }

    /** 随便一个能放三连音的位置；没有时 null。 */
    private static Triplets.Slot slot(Random r, Score s, int part, int staff) {
        int voice = ScoreQuery.voiceOfStaff(s.parts().get(part), staff);
        List<Event> events = voice < 0 ? List.of() : s.parts().get(part).voices().get(voice).events();
        List<Triplets.Slot> all = Triplets.slots(s.timeSigs(), r.nextInt(3), events, new NotatedValue(r.nextInt(7), 0), r.nextInt(3) > 0);
        return all.isEmpty() ? null : all.get(r.nextInt(all.size()));
    }

    private static Score checkMoved(ScoreOps.Moved m) {
        assertTrue(ScoreQuery.find(m.score(), m.ref()), "moved ref must point at the note");
        return m.score();
    }

    private static int tick(Random r) {
        if (r.nextInt(40) == 0) return -240;
        int t = r.nextInt(24) * 240;
        if (r.nextInt(8) == 0) t += r.nextInt(240);
        return t;
    }

    private static NotatedValue value(Random r) {
        if (r.nextInt(40) == 0) return new NotatedValue(6, 3); // 非整数 tick
        return new NotatedValue(r.nextInt(7), r.nextInt(4) == 0 ? 1 : 0);
    }

    private static int midi(Random r) {
        int k = r.nextInt(60);
        if (k == 0) return 128;
        if (k == 1) return -1;
        if (k == 2) return 127;
        if (k == 3) return 0;
        return 36 + r.nextInt(60);
    }

    private static List<NoteRef> allNotes(Score s) {
        List<NoteRef> out = new ArrayList<>();
        for (int p = 0; p < s.parts().size(); p++) {
            List<Voice> vs = s.parts().get(p).voices();
            for (int v = 0; v < vs.size(); v++) {
                for (Event e : vs.get(v).events()) {
                    if (e instanceof ChordEvent c) {
                        for (NotePitch x : c.pitches()) out.add(new NoteRef(p, v, c.tick(), x.midi()));
                    }
                }
            }
        }
        return out;
    }

    private static NoteRef note(Random r, Score s) {
        List<NoteRef> all = allNotes(s);
        if (all.isEmpty() || r.nextInt(25) == 0) return new NoteRef(0, 0, 7, 60); // 不存在
        return all.get(r.nextInt(all.size()));
    }

    private static EventRef event(Random r, Score s) {
        List<EventRef> all = new ArrayList<>();
        for (int p = 0; p < s.parts().size(); p++) {
            List<Voice> vs = s.parts().get(p).voices();
            for (int v = 0; v < vs.size(); v++) {
                for (Event e : vs.get(v).events()) all.add(new EventRef(p, v, e.tick()));
            }
        }
        if (all.isEmpty() || r.nextInt(25) == 0) return new EventRef(0, 9, 0);
        return all.get(r.nextInt(all.size()));
    }
}
