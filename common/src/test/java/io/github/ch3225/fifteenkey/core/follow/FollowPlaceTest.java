package io.github.ch3225.fifteenkey.core.follow;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 调定了之后十五键放在哪个八度（决策 #70）：先保住最上面那条线，差不多时取高的，
 * “超出音域”开着时可以伸到乐器音域外面。按键编号 = MIDI − 21。
 */
class FollowPlaceTest {
    private static final int Q = 480;
    private static final int[] KEYS = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};
    /** 十五键第一个键放在这些音上时的按键编号。 */
    private static final int C4 = 60 - 21, C5 = 72 - 21, A2 = 45 - 21, A3 = 57 - 21, A4 = 69 - 21, G3 = 55 - 21;
    /** 里拉琴、小提琴这一类（八度 1 ~ 5）：发得出 12 ~ 71，十五键全在音域里时第一个键最高到 47。 */
    private static final int LYRE_LOW = 12, LYRE_HIGH = 71, LYRE_TOP_INSIDE = 47;

    private static Score score(List<Event> events) {
        Part p = new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, events)));
        return new Score(new ScoreMeta("t", "", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR, List.of(p));
    }

    /** 每拍一个和弦（或单音）。 */
    private static FollowTrack beats(int[]... chords) {
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < chords.length; i++) {
            events.add(ChordEvent.of(i * Q, Q, 90, chords[i]));
        }
        return new FollowTrack(score(events));
    }

    private static int[][] repeat(int times, int[]... chords) {
        int[][] out = new int[times * chords.length][];
        for (int i = 0; i < out.length; i++) {
            out[i] = chords[i % chords.length];
        }
        return out;
    }

    @Test
    void theTopLineWinsOverTheChordsBelowIt() {
        // 每拍：下面 C4 E4 G4 三个和弦音，上面一个旋律音（E6 G6 C7 D6）。C4 那个位置弹得到的音更多（每拍三个），
        // 但旋律一个都够不着；C5 那个位置每拍只弹得到一个，正好是旋律
        FollowTrack t = beats(repeat(4, new int[]{60, 64, 67, 88}, new int[]{60, 64, 67, 91},
                new int[]{60, 64, 67, 96}, new int[]{60, 64, 67, 86}));
        FollowTrack.Home h = t.home(0, 0, KEYS, 0, 71);
        assertEquals(0, h.tonic());
        assertEquals(C5, h.position(), "最上面那条线要先保住");
    }

    @Test
    void octaveDoublingDoesNotPullTheKeysDown() {
        // 旋律 E5..E6 用八度重复（下面一个八度同时按）：两条线合起来超过两个八度。
        // C4（C4..C6）弹得到下面整条和上面的一部分，C5（C5..C7）弹得到上面整条和下面的一部分
        int[] upper = {76, 79, 84, 86, 88, 84, 81, 79, 88, 86, 84, 79};
        int[][] chords = new int[upper.length][];
        for (int i = 0; i < upper.length; i++) {
            chords[i] = new int[]{upper[i] - 12, upper[i]};
        }
        assertEquals(C5, beats(repeat(2, chords)).home(0, 0, KEYS, 0, 71).position());
    }

    @Test
    void aSingleLineStillGoesWhereMostOfItsNotesAre() {
        // 一条单旋律：十二个音在 C4..B4，两个高音 D6、E6。为了两个高音丢掉十二个不值得
        int[][] line = {{60}, {62}, {64}, {65}, {67}, {69}, {71}, {60}, {64}, {67}, {62}, {65}, {86}, {88}};
        assertEquals(C4, beats(line).home(0, 0, KEYS, 0, 71).position());
    }

    @Test
    void whenTwoPlacesAreAboutAsGoodTheHigherOneWins() {
        // 两个位置各弹得到十个音：C4 丢四个高的（D6 E6 G6 C7），C5 丢四个低的（C4 D4 E4 G4）
        int[][] line = {{60}, {62}, {64}, {67}, {72}, {74}, {76}, {79}, {81}, {84}, {86}, {88}, {91}, {96}};
        assertEquals(C5, beats(line).home(0, 0, KEYS, 0, 71).position(), "宁可丢低音，不丢高音");
    }

    @Test
    void theKeysMayReachBeyondTheRangeInsteadOfDroppingAnOctave() {
        // A 大调，A4..E6，里拉琴都发得出。A4 那个位置（A4..A6）只有最上面的 A6 一个键出了音域
        int[][] line = {{69}, {71}, {73}, {74}, {76}, {78}, {80}, {81}, {83}, {85}, {86}, {88}, {85}, {81}, {76}, {69}};
        FollowTrack t = beats(line);
        assertEquals(A3, t.home(0, 0, KEYS, LYRE_LOW, LYRE_TOP_INSIDE, LYRE_LOW, LYRE_HIGH).position(), "只能在音域里面时：A3，高的五个音够不着");
        FollowTrack.Home beyond = t.home(0, 0, KEYS, 0, LYRE_HIGH, LYRE_LOW, LYRE_HIGH);
        assertEquals(9, beyond.tonic());
        assertEquals(A4, beyond.position(), "可以伸出去时：A4，一个音都不丢");
    }

    @Test
    void notesTheInstrumentCannotPlayDoNotCount() {
        // 同上，再加一大串里拉琴发不出的 A6、B6：它们既不算弹得到，也不算“太高够不着”，不能把十五键再往上拉
        List<int[]> line = new ArrayList<>(List.of(new int[]{69}, new int[]{71}, new int[]{73}, new int[]{74}, new int[]{76},
                new int[]{78}, new int[]{80}, new int[]{81}, new int[]{83}, new int[]{85}, new int[]{86}, new int[]{88}));
        for (int i = 0; i < 80; i++) {
            line.add(new int[]{i % 2 == 0 ? 93 : 95});
        }
        FollowTrack t = beats(line.toArray(new int[0][]));
        assertEquals(A4, t.home(0, 0, KEYS, 0, LYRE_HIGH, LYRE_LOW, LYRE_HIGH).position());
    }

    @Test
    void whenNothingIsGainedTheKeysStayInsideTheRange() {
        // 小号一类（最低 A2）：三个音 A2 B2 C#3，A1 和 A2 两个位置都弹得到；A1 有一半的键在音域外面，白白暗着
        int[][] line = repeat(6, new int[]{45}, new int[]{47}, new int[]{49});
        assertEquals(A2, beats(line).home(0, 0, KEYS, 0, 71, 24, 71).position());
    }

    @Test
    void turkishMarchOnALyre() {
        FollowTrack t = new FollowTrack(PresetScores.get("turkish_march"));
        int inC = 0;
        int inA = 0;
        for (FollowTrack.Note n : t.notes()) {
            if (n.part() != 0) {
                continue;
            }
            FollowTrack.Home h = t.home(0, n.startTick(), KEYS, 0, LYRE_HIGH, LYRE_LOW, LYRE_HIGH);
            if (h.tonic() == 0) {
                assertEquals(C4, h.position());
                inC++;
            } else {
                assertEquals(9, h.tonic());
                assertEquals(A4, h.position(), "A 大调、升 f 小调的几段在 A4，不在 A3");
                inA++;
            }
            // “超出音域”关着时这几段只能在 A3（原来的样子）
            FollowTrack.Home inside = t.home(0, n.startTick(), KEYS, LYRE_LOW, LYRE_TOP_INSIDE, LYRE_LOW, LYRE_HIGH);
            assertEquals(h.tonic() == 0 ? C4 : A3, inside.position());
        }
        assertTrue(inC > 400 && inA > 800, inC + " / " + inA);
    }

    @Test
    void theSwanAccompanimentKeepsItsTopLine() {
        // 《天鹅》的钢琴声部：分解和弦，低音把位置往下拉；最上面那条线在 G3..C5
        FollowTrack t = new FollowTrack(PresetScores.get("le_cygne"));
        int piano = -1;
        for (int p = 0; p < t.partCount(); p++) {
            if ("Piano".equals(t.partName(p))) {
                piano = p;
            }
        }
        assertTrue(piano >= 0);
        assertEquals(G3, t.home(piano, 0, KEYS, 0, 71).position());
    }
}
