package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link Score#sameMusic}：只看音乐内容，不看标题、版本、声部名和默认乐器。 */
class SameMusicTest {
    private static final int Q = 480;

    private static Score score(String title, int version, String part, int instrument, int bpm100, int midi) {
        Part p = new Part(part, instrument, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, Q, 90, 60), ChordEvent.of(Q, Q, 90, midi)))));
        return new Score(new ScoreMeta(title, "", version), TempoMap.constant(bpm100), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(p));
    }

    @Test
    void labelsDoNotMatter() {
        assertTrue(score("a", 1, "x", 0, 12000, 62).sameMusic(score("b", 7, "y", 3, 12000, 62)));
    }

    @Test
    void notesAndTempoMatter() {
        Score s = score("a", 1, "x", 0, 12000, 62);
        assertFalse(s.sameMusic(score("a", 1, "x", 0, 12000, 64)));
        assertFalse(s.sameMusic(score("a", 1, "x", 0, 9000, 62)));
    }

    @Test
    void presetCopyIsTheSame() {
        Score s = PresetScores.get("twinkle");
        assertTrue(s.sameMusic(new Score(new ScoreMeta("copy", "me", 2), s.tempo(), s.timeSigs(), s.keySigs(), s.parts())));
        assertFalse(s.sameMusic(PresetScores.get("auld_lang_syne")));
    }
}
