package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreCodec;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** core.edit 测试公共工具。 */
final class EditTesting {
    static final NotatedValue W = new NotatedValue(NotatedValue.WHOLE, 0);
    static final NotatedValue H = new NotatedValue(NotatedValue.HALF, 0);
    static final NotatedValue DH = new NotatedValue(NotatedValue.HALF, 1);
    static final NotatedValue Q = new NotatedValue(NotatedValue.QUARTER, 0);
    static final NotatedValue DQ = new NotatedValue(NotatedValue.QUARTER, 1);
    static final NotatedValue E = new NotatedValue(NotatedValue.EIGHTH, 0);
    static final NotatedValue S16 = new NotatedValue(NotatedValue.SIXTEENTH, 0);
    static final int BAR = 1920;

    private EditTesting() {
    }

    /** 合法、且编解码往返不变。返回 s 本身便于链式。 */
    static Score ok(Score s) {
        assertEquals(List.of(), s.validate(), "score must be valid");
        assertEquals(s, ScoreCodec.decode(ScoreCodec.encode(s)), "codec round trip");
        return s;
    }

    static Score score(int fifths, Part... parts) {
        KeySigMap k = fifths == 0 ? KeySigMap.C_MAJOR : new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
        return new Score(new ScoreMeta("t", "", 3), TempoMap.constant(12000), TimeSigMap.COMMON, k, List.of(parts));
    }

    static Score score(Part... parts) {
        return score(0, parts);
    }

    /** 单行高音谱表、一条旋律线。 */
    static Part treble(Event... events) {
        return new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))));
    }

    static Part part(StaffType t, Voice... voices) {
        return new Part("p", 0, t, List.of(voices));
    }

    static Voice voice(int staff, Event... events) {
        return new Voice(staff, List.of(events));
    }

    static ChordEvent c(int tick, int dur, int... midis) {
        return ChordEvent.of(tick, dur, 100, midis);
    }

    /** 带拼写的单音。 */
    static ChordEvent spelled(int tick, int dur, int midi, Spelling sp) {
        return new ChordEvent(tick, dur, List.of(new NotePitch(midi, sp, false, null)), 100, null, null);
    }

    /** 某音带延音线的和弦。 */
    static ChordEvent tied(int tick, int dur, int midi) {
        return new ChordEvent(tick, dur, List.of(new NotePitch(midi, null, true, null)), 100, null, null);
    }

    static List<Event> events(Score s, int part, int voice) {
        return s.parts().get(part).voices().get(voice).events();
    }

    static List<Integer> midis(Event e) {
        List<Integer> out = new ArrayList<>();
        for (NotePitch p : ((ChordEvent) e).pitches()) out.add(p.midi());
        return out;
    }

    static NotePitch pitch(Score s, NoteRef r) {
        ChordEvent c = (ChordEvent) ScoreQuery.eventStartingAt(s, r.part(), r.voice(), r.tick());
        for (NotePitch p : c.pitches()) if (p.midi() == r.midi()) return p;
        throw new AssertionError("no pitch " + r);
    }

    /** 第 0 声部第 0 旋律线起点为 tick 的和弦里 midi 音是否带延音线。 */
    static boolean tieOf(Score s, int tick, int midi) {
        return pitch(s, new NoteRef(0, 0, tick, midi)).tieNext();
    }

    static void assertKey(String key, org.junit.jupiter.api.function.Executable ex) {
        EditException e = assertThrows(EditException.class, ex);
        assertEquals(key, e.messageKey());
        assertTrue(e.messageKey().startsWith("fifteen_key_ensemble.editor.error."));
    }
}
