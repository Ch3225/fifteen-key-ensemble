package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScoreValidateTest {
    static Score score(Part... parts) {
        return new Score(new ScoreMeta("t", "a", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(parts));
    }

    static Score single(Event... events) {
        return score(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events)))));
    }

    static ChordEvent with(NotePitch p) {
        return new ChordEvent(0, 480, List.of(p), 80, null, null);
    }

    static void assertProblem(Score s, String fragment) {
        List<String> ps = s.validate();
        assertTrue(ps.stream().anyMatch(p -> p.contains(fragment)), () -> "expected '" + fragment + "' in " + ps);
    }

    @Test
    void validScoreHasNoProblems() {
        NotatedValue eighth = new NotatedValue(NotatedValue.EIGHTH, 0);
        Tuplet trip = new Tuplet(3, 2, 0);
        Voice upper = new Voice(0, List.of(
                new ChordEvent(0, 480, List.of(new NotePitch(60, new Spelling(0, 0), true, null), NotePitch.of(64)), 80,
                        null, new NotatedValue(NotatedValue.QUARTER, 0)),
                new ChordEvent(480, 480, List.of(new NotePitch(60, null, false,
                        new Glissando(72, Glissando.Type.STRAIGHT))), 80, null, null),
                RestEvent.of(960, 480),
                new ChordEvent(1440, 160, List.of(NotePitch.of(67)), 80, trip, eighth),
                new ChordEvent(1600, 160, List.of(NotePitch.of(69)), 80, trip, eighth),
                new RestEvent(1760, 160, trip, eighth)));
        Voice upper2 = new Voice(0, List.of(ChordEvent.of(0, 1920, 60, 55)));
        Voice lower = new Voice(1, List.of(ChordEvent.of(0, 1920, 70, 36, 43)));
        Part piano = new Part("Piano", 0, StaffType.GRAND, List.of(upper, upper2, lower),
                List.of(new DynamicMark(0, Dynamic.MF)), List.of(new Hairpin(0, 960, true)));
        assertEquals(List.of(), score(piano).validate());
    }

    @Test
    void overlapsDetectedForChordsAndRests() {
        assertProblem(single(ChordEvent.of(0, 960, 80, 60), ChordEvent.of(480, 480, 80, 62)), "overlaps previous event");
        assertProblem(single(ChordEvent.of(0, 960, 80, 60), RestEvent.of(480, 480)), "overlaps previous event");
        assertProblem(single(ChordEvent.of(0, 1920, 80, 60), ChordEvent.of(480, 240, 80, 62),
                ChordEvent.of(960, 240, 80, 64)), "event 2 @960: overlaps");
        assertEquals(List.of(), single(ChordEvent.of(0, 480, 80, 60), ChordEvent.of(480, 480, 80, 62)).validate());
    }

    @Test
    void ordersTicksAndDurationsChecked() {
        assertProblem(single(ChordEvent.of(960, 480, 80, 60), ChordEvent.of(0, 480, 80, 62)), "not sorted");
        assertProblem(single(ChordEvent.of(0, 0, 80, 60)), "non-positive duration 0");
        assertProblem(single(ChordEvent.of(0, -5, 80, 60)), "non-positive duration -5");
        assertProblem(single(RestEvent.of(0, -1)), "non-positive duration");
        assertProblem(single(ChordEvent.of(-10, 480, 80, 60)), "negative tick");
    }

    @Test
    void pitchVelocityAndGlissandoRanges() {
        assertProblem(single(ChordEvent.of(0, 480, 80, 128)), "pitch out of range 128");
        assertProblem(single(ChordEvent.of(0, 480, 80, -1)), "pitch out of range -1");
        assertProblem(single(ChordEvent.of(0, 480, 128, 60)), "velocity out of range 128");
        assertProblem(single(ChordEvent.of(0, 480, 80, 60, 60)), "duplicate pitch 60");
        assertProblem(single(with(new NotePitch(60, null, false, new Glissando(200, Glissando.Type.CHROMATIC)))),
                "glissando target out of range 200");
    }

    @Test
    void voiceCountAndStaffIndex() {
        List<Voice> five = new ArrayList<>();
        for (int i = 0; i < 5; i++) five.add(new Voice(0, List.of()));
        assertProblem(score(new Part("p", 0, StaffType.SINGLE_TREBLE, five)), "5 voices on staff 0 (max 4)");
        List<Voice> ok = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ok.add(new Voice(0, List.of()));
            ok.add(new Voice(1, List.of()));
        }
        assertEquals(List.of(), score(new Part("p", 0, StaffType.GRAND, ok)).validate());
        assertProblem(score(new Part("p", 0, StaffType.SINGLE_BASS, List.of(new Voice(1, List.of())))),
                "invalid staff 1 for SINGLE_BASS");
        assertProblem(score(new Part("p", 0, StaffType.GRAND, List.of(new Voice(2, List.of())))), "invalid staff 2");
    }

    @Test
    void danglingTiesDetected() {
        NotePitch tied = new NotePitch(60, null, true, null);
        assertProblem(single(with(tied)), "tie on pitch 60");
        assertProblem(single(with(tied), ChordEvent.of(480, 480, 80, 62)), "tie on pitch 60");
        assertProblem(single(with(tied), ChordEvent.of(600, 480, 80, 60)), "tie on pitch 60");
        assertProblem(single(with(tied), RestEvent.of(480, 480)), "tie on pitch 60");
        assertEquals(List.of(), single(with(tied), ChordEvent.of(480, 480, 80, 60, 64)).validate());
    }

    @Test
    void spellingChecked() {
        assertProblem(single(with(new NotePitch(60, new Spelling(1, 0), false, null))), "does not match pitch 60");
        assertProblem(single(with(new NotePitch(60, new Spelling(9, 0), false, null))), "invalid spelling");
        assertEquals(List.of(), single(with(new NotePitch(61, new Spelling(1, -1), false, null))).validate());
    }

    @Test
    void notatedValuesAndTupletsChecked() {
        assertProblem(single(new ChordEvent(0, 160, List.of(NotePitch.of(60)), 80, null,
                new NotatedValue(NotatedValue.EIGHTH, 0))), "does not match duration 160");
        assertProblem(single(new ChordEvent(0, 240, List.of(NotePitch.of(60)), 80, new Tuplet(3, 2, 0),
                new NotatedValue(NotatedValue.EIGHTH, 0))), "tuplet 3:2) does not match duration 240");
        assertProblem(single(new ChordEvent(0, 160, List.of(NotePitch.of(60)), 80, new Tuplet(0, 2, 0), null)),
                "invalid tuplet 0:2");
        assertProblem(single(new RestEvent(0, 160, new Tuplet(3, 2, -1), null)), "invalid tuplet");
        assertProblem(single(new RestEvent(0, 160, null, new NotatedValue(9, 0))), "invalid notated value");
        assertProblem(single(new RestEvent(0, 160, null, new NotatedValue(NotatedValue.SIXTY_FOURTH, 2))),
                "not a whole number of ticks");
        // 五连音十六分：5 个占 4 个十六分 → 每个 96 tick
        assertEquals(List.of(), single(new ChordEvent(0, 96, List.of(NotePitch.of(60)), 80, new Tuplet(5, 4, 1),
                new NotatedValue(NotatedValue.SIXTEENTH, 0))).validate());
    }

    @Test
    void partAndMetaChecks() {
        Part p = new Part("p", -1, StaffType.SINGLE_TREBLE, List.of(),
                List.of(new DynamicMark(-5, Dynamic.P)), List.of(new Hairpin(960, 960, false)));
        Score s = score(p);
        assertProblem(s, "invalid default instrument -1");
        assertProblem(s, "dynamic P at negative tick -5");
        assertProblem(s, "invalid hairpin 960..960");
        Score neg = new Score(new ScoreMeta("t", "a", -1), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, List.of());
        assertProblem(neg, "negative version");
        assertTrue(single(ChordEvent.of(0, 480, 80, 60)).validate().isEmpty());
    }
}
