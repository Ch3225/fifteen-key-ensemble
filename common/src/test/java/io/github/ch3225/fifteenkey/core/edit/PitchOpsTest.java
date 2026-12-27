package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Glissando;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static io.github.ch3225.fifteenkey.core.edit.ScoreOps.*;
import static org.junit.jupiter.api.Assertions.*;

/** setPitch / 半音、调内、八度移动。 */
class PitchOpsTest {
    private static final Spelling C_SHARP = new Spelling(0, 1);
    private static final Spelling D_FLAT = new Spelling(1, -1);

    private static NoteRef ref(int tick, int midi) {
        return new NoteRef(0, 0, tick, midi);
    }

    /** 单音乐谱，调号 fifths。 */
    private static Score one(int fifths, int midi) {
        return score(fifths, treble(c(0, 480, midi)));
    }

    @Test
    void setPitchSimple() {
        Score s = one(0, 60);
        Score r = ok(setPitch(s, ref(0, 60), 61, D_FLAT));
        assertEquals(new NotePitch(61, D_FLAT, false, null), pitch(r, ref(0, 61)));
        Moved m = movePitch(s, ref(0, 60), 61, null);
        assertEquals(ref(0, 61), m.ref());
        assertTrue(ScoreQuery.find(m.score(), m.ref()));
    }

    @Test
    void setPitchSameMidiChangesOnlySpelling() {
        Score s = one(0, 61);
        Score r = ok(setPitch(s, ref(0, 61), 61, C_SHARP));
        assertEquals(C_SHARP, pitch(r, ref(0, 61)).spelling());
        assertSame(r, setPitch(r, ref(0, 61), 61, C_SHARP));
        assertSame(s, setPitch(s, ref(0, 61), 61, null));
    }

    @Test
    void setPitchMergesIntoExistingChordPitch() {
        Score s = ok(score(treble(c(0, 480, 60, 64, 67))));
        Moved m = movePitch(s, ref(0, 60), 64, null);
        ok(m.score());
        assertEquals(List.of(64, 67), midis(events(m.score(), 0, 0).get(0)));
        assertEquals(ref(0, 64), m.ref());
        // 移动后保持升序
        Score r = ok(setPitch(s, ref(0, 60), 65, null));
        assertEquals(List.of(64, 65, 67), midis(events(r, 0, 0).get(0)));
    }

    @Test
    void setPitchKeepsGlissAndHandlesTies() {
        NotePitch g = new NotePitch(60, null, true, new Glissando(72, Glissando.Type.values()[0]));
        Score s = ok(score(treble(new ChordEvent(0, 480, List.of(g), 100, null, null), c(480, 480, 60, 62),
                c(960, 480, 62))));
        Score r = ok(setPitch(s, ref(0, 60), 62, null)); // 后继有 62 → 延音线保留
        assertTrue(pitch(r, ref(0, 62)).tieNext());
        assertEquals(g.gliss(), pitch(r, ref(0, 62)).gliss());
        Score r2 = ok(setPitch(s, ref(0, 60), 64, null)); // 后继没有 64 → 延音线去掉
        assertFalse(pitch(r2, ref(0, 64)).tieNext());
        Score r3 = ok(setPitch(s, ref(480, 60), 59, null)); // 前一个音的延音线失去目标
        assertFalse(pitch(r3, ref(0, 60)).tieNext());
    }

    @Test
    void setPitchValidation() {
        Score s = score(treble(c(0, 480, 60), RestEvent.of(480, 480)));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> setPitch(s, ref(0, 60), 128, null));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> setPitch(s, ref(0, 60), -1, null));
        assertKey(ERR_SPELLING_MISMATCH, () -> setPitch(s, ref(0, 60), 61, new Spelling(1, 0)));
        assertKey(ERR_NOTE_NOT_FOUND, () -> setPitch(s, ref(0, 61), 62, null));
        assertKey(ERR_NOTE_NOT_FOUND, () -> setPitch(s, ref(480, 60), 62, null));
    }

    @Test
    void chromaticSpelling() {
        // C 大调：上行用升号，下行用降号，调内音自动
        assertEquals(C_SHARP, pitch(ok(transposeChromatic(one(0, 60), ref(0, 60), 1)), ref(0, 61)).spelling());
        assertEquals(D_FLAT, pitch(ok(transposeChromatic(one(0, 62), ref(0, 62), -1)), ref(0, 61)).spelling());
        assertNull(pitch(ok(transposeChromatic(one(0, 60), ref(0, 60), 2)), ref(0, 62)).spelling());
        assertNull(pitch(ok(transposeChromatic(one(0, 61), ref(0, 61), -1)), ref(0, 60)).spelling());
        // G 大调（1♯）：F→♯F 是调内音；C→♯C 不是
        assertNull(pitch(ok(transposeChromatic(one(1, 65), ref(0, 65), 1)), ref(0, 66)).spelling());
        assertEquals(C_SHARP, pitch(ok(transposeChromatic(one(1, 60), ref(0, 60), 1)), ref(0, 61)).spelling());
        // G 大调里 ♯F 下行到 F：不在调内，降号一侧 = 本位 F
        assertEquals(new Spelling(3, 0), pitch(ok(transposeChromatic(one(1, 66), ref(0, 66), -1)), ref(0, 65)).spelling());
        // F 大调（1♭）：A→♭B 调内；G→♭G
        assertNull(pitch(ok(transposeChromatic(one(-1, 69), ref(0, 69), 1)), ref(0, 70)).spelling());
        assertEquals(new Spelling(4, -1), pitch(ok(transposeChromatic(one(-1, 67), ref(0, 67), -1)), ref(0, 66)).spelling());
        // F 大调里 ♭B 上行到 B：本位 B
        assertEquals(new Spelling(6, 0), pitch(ok(transposeChromatic(one(-1, 70), ref(0, 70), 1)), ref(0, 71)).spelling());
        // E 大调（4♯）：♯D 调内
        assertNull(pitch(ok(transposeChromatic(one(4, 62), ref(0, 62), 1)), ref(0, 63)).spelling());
        // 降 E 大调（3♭）：♭A 调内；♯F 不在调内上行
        assertNull(pitch(ok(transposeChromatic(one(-3, 67), ref(0, 67), 1)), ref(0, 68)).spelling());
        assertEquals(new Spelling(3, 1), pitch(ok(transposeChromatic(one(-3, 65), ref(0, 65), 1)), ref(0, 66)).spelling());
    }

    @Test
    void chromaticUsesKeyInForceAtTheNote() {
        Score s = new Score(score(treble(c(0, 480, 65), c(BAR, 480, 65))).meta(), score(treble()).tempo(),
                score(treble()).timeSigs(), new KeySigMap(List.of(new KeySigMap.Change(BAR, 1))),
                List.of(treble(c(0, 480, 65), c(BAR, 480, 65))));
        ok(s);
        assertEquals(new Spelling(3, 1), pitch(ok(transposeChromatic(s, ref(0, 65), 1)), ref(0, 66)).spelling());
        assertNull(pitch(ok(transposeChromatic(s, ref(BAR, 65), 1)), ref(BAR, 66)).spelling());
    }

    @Test
    void chromaticBoundsAndMerge() {
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeChromatic(one(0, 127), ref(0, 127), 1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeChromatic(one(0, 0), ref(0, 0), -1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeChromatic(one(0, 60), ref(0, 60), Integer.MAX_VALUE));
        assertKey(ERR_NOTE_NOT_FOUND, () -> transposeChromatic(one(0, 60), ref(0, 61), 0));
        ok(transposeChromatic(one(0, 126), ref(0, 126), 1));
        ok(transposeChromatic(one(0, 1), ref(0, 1), -1));
        Score s = one(0, 60);
        assertSame(s, transposeChromatic(s, ref(0, 60), 0));
        Moved m = moveChromatic(score(treble(c(0, 480, 60, 61))), ref(0, 60), 1);
        assertEquals(List.of(61), midis(events(ok(m.score()), 0, 0).get(0)));
        assertEquals(ref(0, 61), m.ref());
    }

    @Test
    void diatonicInKeys() {
        // C 大调
        assertEquals(ref(0, 62), moveDiatonic(one(0, 60), ref(0, 60), 1).ref());
        assertEquals(ref(0, 65), moveDiatonic(one(0, 64), ref(0, 64), 1).ref());
        assertEquals(ref(0, 59), moveDiatonic(one(0, 60), ref(0, 60), -1).ref());
        assertEquals(ref(0, 72), moveDiatonic(one(0, 60), ref(0, 60), 7).ref());
        // G 大调：E → ♯F
        Moved g = moveDiatonic(one(1, 64), ref(0, 64), 1);
        assertEquals(ref(0, 66), g.ref());
        assertNull(pitch(ok(g.score()), g.ref()).spelling());
        // F 大调：A → ♭B；C → ♭B（向下一格）
        assertEquals(ref(0, 70), moveDiatonic(one(-1, 69), ref(0, 69), 1).ref());
        assertEquals(ref(0, 58), moveDiatonic(one(-1, 60), ref(0, 60), -1).ref());
        // D 大调：♯C 下一格 → B
        assertEquals(ref(0, 59), moveDiatonic(one(2, 61), ref(0, 61), -1).ref());
        // ♭B 大调（2♭）：♭B 上七格 → 高八度 ♭B
        assertEquals(ref(0, 82), moveDiatonic(one(-2, 70), ref(0, 70), 7).ref());
        // 升 C 大调（7♯）/ 降 C 大调（7♭）
        assertEquals(ref(0, 63), moveDiatonic(one(7, 61), ref(0, 61), 1).ref()); // ♯C → ♯D
        assertEquals(ref(0, 61), moveDiatonic(one(-7, 59), ref(0, 59), 1).ref()); // ♭C(59) → ♭D
    }

    @Test
    void diatonicStartsFromStoredSpelling() {
        // C 大调里存成 ♭D 的 61：上一格是 E；存成 ♯C 的 61：上一格是 D
        Score dflat = score(treble(spelled(0, 480, 61, D_FLAT)));
        Score csharp = score(treble(spelled(0, 480, 61, C_SHARP)));
        assertEquals(ref(0, 64), moveDiatonic(dflat, ref(0, 61), 1).ref());
        assertEquals(ref(0, 62), moveDiatonic(csharp, ref(0, 61), 1).ref());
        assertNull(pitch(ok(moveDiatonic(csharp, ref(0, 61), 1).score()), ref(0, 62)).spelling());
    }

    @Test
    void diatonicBounds() {
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeDiatonic(one(0, 127), ref(0, 127), 1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeDiatonic(one(0, 0), ref(0, 0), -1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeDiatonic(one(0, 60), ref(0, 60), 1000));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeDiatonic(one(0, 60), ref(0, 60), Integer.MIN_VALUE));
        // G9 = 127 在 C 大调里向下一格可以；F 大调里 125(F9) 上一格 = G9
        ok(transposeDiatonic(one(0, 127), ref(0, 127), -1));
        assertEquals(ref(0, 127), moveDiatonic(one(-1, 125), ref(0, 125), 1).ref());
        Score s = one(0, 60);
        assertSame(s, transposeDiatonic(s, ref(0, 60), 0));
    }

    @Test
    void octave() {
        Moved m = moveOctave(score(treble(spelled(0, 480, 61, D_FLAT))), ref(0, 61), 1);
        assertEquals(ref(0, 73), m.ref());
        assertEquals(D_FLAT, pitch(ok(m.score()), m.ref()).spelling());
        assertEquals(ref(0, 36), moveOctave(one(0, 60), ref(0, 60), -2).ref());
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeOctave(one(0, 120), ref(0, 120), 1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeOctave(one(0, 11), ref(0, 11), -1));
        assertKey(ERR_PITCH_OUT_OF_RANGE, () -> transposeOctave(one(0, 60), ref(0, 60), Integer.MAX_VALUE));
        Score chord = score(treble(c(0, 480, 60, 72)));
        Score r = ok(transposeOctave(chord, ref(0, 60), 1));
        assertEquals(List.of(72), midis(events(r, 0, 0).get(0)));
        assertSame(chord, transposeOctave(chord, ref(0, 60), 0));
    }

    @Test
    void movesInOtherPartAndVoice() {
        Part p2 = part(io.github.ch3225.fifteenkey.core.score.StaffType.GRAND, voice(0, c(0, 480, 72)), voice(1, c(0, 480, 48)));
        Score s = ok(score(treble(c(0, 480, 60)), p2));
        Moved m = moveOctave(s, new NoteRef(1, 1, 0, 48), -1);
        ok(m.score());
        assertEquals(new NoteRef(1, 1, 0, 36), m.ref());
        assertEquals(s.parts().get(0), m.score().parts().get(0));
        assertEquals(List.of(c(0, 480, 72)), events(m.score(), 1, 0));
    }
}
