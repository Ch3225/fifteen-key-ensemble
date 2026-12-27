package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ScoreTimeline.Kind;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline.PlaybackEvent;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline.SoundingNote;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScoreTimelineTest {
    private static Score score(TempoMap tempo, Part... parts) {
        return new Score(new ScoreMeta("t", "a", 1), tempo, TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(parts));
    }

    private static Part part(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    private static ChordEvent chord(int tick, int dur, NotePitch... ps) {
        return new ChordEvent(tick, dur, List.of(ps), 90, null, null);
    }

    private static NotePitch tied(int midi) {
        return new NotePitch(midi, null, true, null);
    }

    @Test
    void simpleNotesAt120Bpm() {
        Part p = part(ChordEvent.of(0, 480, 90, 60), ChordEvent.of(480, 480, 70, 62));
        ScoreTimeline tl = new ScoreTimeline(score(TempoMap.constant(12000), p));
        List<PlaybackEvent> ev = tl.notesBetween(p, 0, 10);
        assertEquals(4, ev.size());
        assertEquals(Kind.ON, ev.get(0).kind());
        assertEquals(0.0, ev.get(0).seconds(), 1e-12);
        assertEquals(60, ev.get(0).note().midi());
        assertEquals(Kind.OFF, ev.get(1).kind()); // 同一时刻先关后开
        assertEquals(0.5, ev.get(1).seconds(), 1e-12);
        assertEquals(60, ev.get(1).note().midi());
        assertEquals(Kind.ON, ev.get(2).kind());
        assertEquals(62, ev.get(2).note().midi());
        assertEquals(70, ev.get(2).note().velocity());
        assertEquals(Kind.OFF, ev.get(3).kind());
        assertEquals(1.0, ev.get(3).seconds(), 1e-12);
        assertEquals(1.0, tl.endSeconds(), 1e-12);
    }

    @Test
    void tiesMergeIntoOneSoundingNote() {
        Part p = part(chord(0, 480, tied(60), NotePitch.of(64)), chord(480, 480, tied(60)),
                chord(960, 240, NotePitch.of(60)), chord(1200, 240, NotePitch.of(60)));
        List<SoundingNote> ns = ScoreTimeline.soundingNotes(p, TempoMap.constant(12000));
        assertEquals(3, ns.size());
        assertEquals(60, ns.get(0).midi());
        assertEquals(0, ns.get(0).startTick());
        assertEquals(1200, ns.get(0).endTick());
        assertEquals(1.25, ns.get(0).endSec(), 1e-12);
        assertEquals(64, ns.get(1).midi());
        assertEquals(480, ns.get(1).endTick());
        assertEquals(1200, ns.get(2).startTick()); // 没有延音线的同音高重新起音
        assertEquals(1440, ns.get(2).endTick());
    }

    @Test
    void danglingOrGappedTiesEndNormally() {
        Part p = part(chord(0, 480, tied(60)), chord(480, 480, NotePitch.of(62)),
                chord(960, 480, tied(64)), chord(1600, 480, NotePitch.of(64)));
        List<SoundingNote> ns = ScoreTimeline.soundingNotes(p, TempoMap.constant(12000));
        assertEquals(4, ns.size());
        assertEquals(List.of(0, 480, 960, 1600), ns.stream().map(SoundingNote::startTick).toList());
        assertEquals(List.of(480, 960, 1440, 2080), ns.stream().map(SoundingNote::endTick).toList());
    }

    @Test
    void secondsFollowTempoChangesAndRamps() {
        TempoMap tm = TempoMap.builder().ramp(0, 480, 6000, 12000).point(960, 6000).build();
        Part p = part(ChordEvent.of(0, 480, 90, 60), ChordEvent.of(480, 480, 90, 62), ChordEvent.of(960, 480, 90, 64));
        ScoreTimeline tl = new ScoreTimeline(score(tm, p));
        List<SoundingNote> ns = tl.soundingNotes(p);
        double ln2 = Math.log(2);
        assertEquals(0.0, ns.get(0).startSec(), 1e-12);
        assertEquals(ln2, ns.get(0).endSec(), 1e-12);
        assertEquals(ln2, ns.get(1).startSec(), 1e-12);
        assertEquals(ln2 + 0.5, ns.get(1).endSec(), 1e-12);
        assertEquals(ln2 + 1.5, ns.get(2).endSec(), 1e-12);
        assertEquals(ln2 + 1.5, tl.endSeconds(), 1e-12);
        List<PlaybackEvent> win = tl.notesBetween(p, ln2 + 0.4, ln2 + 0.6);
        assertEquals(2, win.size());
        assertEquals(Kind.OFF, win.get(0).kind());
        assertEquals(Kind.ON, win.get(1).kind());
        assertEquals(64, win.get(1).note().midi());
    }

    @Test
    void consecutiveWindowsCoverEverythingOnce() {
        List<Event> ev = new ArrayList<>();
        for (int i = 0; i < 40; i++) ev.add(ChordEvent.of(i * 240, 120 + (i % 3) * 60, 80, 60 + i % 12, 72));
        Part p = part(ev.toArray(new Event[0]));
        TempoMap tm = TempoMap.builder().point(0, 9000).ramp(2400, 4800, 9000, 18000).build();
        ScoreTimeline tl = new ScoreTimeline(score(tm, p));
        List<PlaybackEvent> all = tl.notesBetween(p, -1, 1e9);
        assertEquals(160, all.size());
        List<PlaybackEvent> pieces = new ArrayList<>();
        double step = 0.05;
        for (double t = 0; t < tl.endSeconds() + step; t += step) pieces.addAll(tl.notesBetween(p, t, t + step));
        assertEquals(all, pieces);
        for (int i = 1; i < all.size(); i++) assertTrue(all.get(i).seconds() >= all.get(i - 1).seconds());
        // 起点含、终点不含
        double x = tm.secondsAt(240);
        assertTrue(tl.notesBetween(p, x, x + 1e-9).stream().anyMatch(e -> e.kind() == Kind.ON));
        assertTrue(tl.notesBetween(p, x - 1e-3, x).stream().noneMatch(e -> e.note().startTick() == 240
                && e.kind() == Kind.ON));
        assertTrue(tl.notesBetween(p, 5, 5).isEmpty());
        assertTrue(tl.notesBetween(p, 5, 4).isEmpty());
    }

    @Test
    void glissandoPassesThroughTieChain() {
        Glissando g = new Glissando(67, Glissando.Type.STRAIGHT);
        Glissando down = new Glissando(55, Glissando.Type.CHROMATIC);
        Part p = part(chord(0, 480, tied(60)), chord(480, 480, new NotePitch(60, null, false, g)),
                chord(960, 480, new NotePitch(62, null, false, down)));
        List<SoundingNote> ns = ScoreTimeline.soundingNotes(p, TempoMap.constant(12000));
        assertEquals(2, ns.size());
        assertEquals(960, ns.get(0).endTick());
        assertEquals(g, ns.get(0).gliss());
        assertEquals(down, ns.get(1).gliss());
    }

    @Test
    void multipleVoicesAndStaves() {
        Part grand = new Part("pf", 0, StaffType.GRAND, List.of(
                new Voice(0, List.of(ChordEvent.of(0, 960, 80, 72))),
                new Voice(0, List.of(ChordEvent.of(0, 480, 60, 67), ChordEvent.of(480, 480, 60, 65))),
                new Voice(1, List.of(ChordEvent.of(0, 960, 70, 48)))));
        ScoreTimeline tl = new ScoreTimeline(score(TempoMap.constant(12000), grand));
        List<SoundingNote> ns = tl.soundingNotes(grand);
        assertEquals(4, ns.size());
        assertEquals(List.of(72, 67, 48, 65), ns.stream().map(SoundingNote::midi).toList());
        assertEquals(List.of(0, 1, 2, 1), ns.stream().map(SoundingNote::voice).toList());
        assertEquals(List.of(0, 0, 1, 0), ns.stream().map(SoundingNote::staff).toList());
        assertEquals(70, ns.get(2).velocity());
        assertEquals(3, tl.notesBetween(grand, 0, 0.1).size());
    }

    @Test
    void restsAreSilentAndResultsAreStable() {
        Part p = part(RestEvent.of(0, 480), ChordEvent.of(480, 480, 80, 60));
        ScoreTimeline tl = new ScoreTimeline(score(TempoMap.constant(12000), p));
        List<PlaybackEvent> a = tl.notesBetween(p, 0, 2);
        assertEquals(2, a.size());
        assertEquals(0.5, a.get(0).seconds(), 1e-12);
        assertEquals(a, tl.notesBetween(p, 0, 2));
        assertThrows(UnsupportedOperationException.class, () -> a.clear());
    }
}
