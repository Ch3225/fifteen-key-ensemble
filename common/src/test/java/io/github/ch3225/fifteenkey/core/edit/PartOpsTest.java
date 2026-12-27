package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
import io.github.ch3225.fifteenkey.core.score.Dynamic;
import io.github.ch3225.fifteenkey.core.score.DynamicMark;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.Hairpin;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.PresetIds;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static io.github.ch3225.fifteenkey.core.edit.ScoreOps.*;
import static org.junit.jupiter.api.Assertions.*;

/** 声部增删排序、改名、乐器、谱表类型；全曲设置。 */
class PartOpsTest {

    private static Part named(String n) {
        return EditorDefaults.emptyPart(n);
    }

    private static List<String> names(Score s) {
        return s.parts().stream().map(Part::name).toList();
    }

    @Test
    void addPart() {
        Score s = score(named("a"));
        Score r = ok(ScoreOps.addPart(s, 1, named("b")));
        r = ok(ScoreOps.addPart(r, 0, named("c")));
        assertEquals(List.of("c", "a", "b"), names(r));
        Score fr = r;
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.addPart(fr, 4, named("x")));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.addPart(fr, -1, named("x")));
        Part bad = new Part("bad", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(1, List.of())));
        assertKey(ERR_INVALID_PART, () -> ScoreOps.addPart(fr, 0, bad));
        Part badNotes = treble(c(0, 480, 60), c(240, 480, 62));
        assertKey(ERR_INVALID_PART, () -> ScoreOps.addPart(fr, 0, badNotes));
    }

    @Test
    void removePart() {
        Score s = score(named("a"), named("b"), named("c"));
        Score r = ok(ScoreOps.removePart(s, 1));
        assertEquals(List.of("a", "c"), names(r));
        r = ok(ScoreOps.removePart(r, 0));
        assertEquals(List.of("c"), names(r));
        Score fr = r;
        assertKey(ERR_LAST_PART, () -> ScoreOps.removePart(fr, 0));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.removePart(fr, 1));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.removePart(s, -1));
    }

    @Test
    void movePart() {
        Score s = score(named("a"), named("b"), named("c"));
        assertEquals(List.of("b", "c", "a"), names(ok(ScoreOps.movePart(s, 0, 2))));
        assertEquals(List.of("c", "a", "b"), names(ok(ScoreOps.movePart(s, 2, 0))));
        assertEquals(List.of("a", "c", "b"), names(ok(ScoreOps.movePart(s, 1, 2))));
        assertSame(s, ScoreOps.movePart(s, 1, 1));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.movePart(s, 0, 3));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> ScoreOps.movePart(s, -1, 0));
    }

    @Test
    void renameAndInstrument() {
        Part withMarks = new Part("a", 3, StaffType.SINGLE_TREBLE, List.of(voice(0, c(0, 480, 60))),
                List.of(new DynamicMark(0, Dynamic.values()[0])), List.of(new Hairpin(0, 480, true)));
        Score s = ok(score(withMarks));
        Score r = ok(renamePart(s, 0, "钢琴"));
        assertEquals("钢琴", r.parts().get(0).name());
        assertEquals(withMarks.voices(), r.parts().get(0).voices());
        assertEquals(withMarks.dynamics(), r.parts().get(0).dynamics());
        assertEquals(withMarks.hairpins(), r.parts().get(0).hairpins());
        assertSame(r, renamePart(r, 0, "钢琴"));
        assertEquals("", ok(renamePart(s, 0, null)).parts().get(0).name());
        assertKey(ERR_PART_OUT_OF_RANGE, () -> renamePart(s, 1, "x"));

        Score i = ok(setInstrument(s, 0, 7));
        assertEquals(7, i.parts().get(0).defaultInstrument());
        assertEquals(withMarks.dynamics(), i.parts().get(0).dynamics());
        assertSame(i, setInstrument(i, 0, 7));
        ok(setInstrument(s, 0, 0));
        assertKey(ERR_INSTRUMENT_OUT_OF_RANGE, () -> setInstrument(s, 0, -1));
        assertKey(ERR_PART_OUT_OF_RANGE, () -> setInstrument(s, 2, 1));
    }

    // ---------------- 谱表类型（决策 #51） ----------------

    private static final Tuplet TRIPLET = new Tuplet(3, 2, 0);

    /** 八分三连音里的一个音（160 tick）。 */
    private static ChordEvent t3(int tick, int... midis) {
        ChordEvent c = c(tick, 160, midis);
        return new ChordEvent(c.tick(), c.duration(), c.pitches(), c.velocity(), TRIPLET, E);
    }

    private static RestEvent r3(int tick) {
        return new RestEvent(tick, 160, TRIPLET, E);
    }

    private static Part first(Score s) {
        return s.parts().get(0);
    }

    /** 声部里所有发声的音（起点、时长、音高），排好序：用来确认换谱表前后一个音都没多、没少、没变。 */
    private static List<String> notes(Part p) {
        List<String> out = new java.util.ArrayList<>();
        for (Voice v : p.voices()) {
            for (Event e : v.events()) {
                if (!(e instanceof ChordEvent c)) continue;
                for (NotePitch np : c.pitches()) {
                    out.add(String.format("%08d %06d %03d %03d %s", c.tick(), c.duration(), np.midi(), c.velocity(), np.tieNext()));
                }
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    @Test
    void trebleBassSwitchKeepsPitches() {
        // 两边的音一样多：高音、低音都能用，只换谱号
        Score s = score(treble(c(0, 480, 72), c(480, 480, 48)));
        Score b = ok(setStaffType(s, 0, StaffType.SINGLE_BASS));
        assertEquals(StaffType.SINGLE_BASS, b.parts().get(0).staffType());
        assertEquals(List.of(c(0, 480, 72), c(480, 480, 48)), events(b, 0, 0));
        Score t = ok(setStaffType(b, 0, StaffType.SINGLE_TREBLE));
        assertEquals(s, t);
        assertSame(s, setStaffType(s, 0, StaffType.SINGLE_TREBLE));
    }

    @Test
    void theBassStaffNeedsBassContentTheTrebleStaffIsAlwaysAllowed() {
        // 两个音在中央 C 及以上，一个在以下：不能改成低音谱表
        Score high = score(treble(c(0, 480, 60), c(480, 480, 72), c(960, 480, 59)));
        assertNull(ScoreQuery.staffTypeBlock(first(high), StaffType.SINGLE_TREBLE));
        assertNull(ScoreQuery.staffTypeBlock(first(high), StaffType.GRAND));
        assertEquals(ERR_STAFF_MOSTLY_HIGH, ScoreQuery.staffTypeBlock(first(high), StaffType.SINGLE_BASS));
        assertKey(ERR_STAFF_MOSTLY_HIGH, () -> setStaffType(high, 0, StaffType.SINGLE_BASS));

        // 低音声部改成高音谱表也可以（低的音用加线）：音低不等于只能写在低音谱表
        Score low = score(part(StaffType.SINGLE_BASS, voice(0, c(0, 480, 43), c(480, 480, 48), c(960, 480, 60))));
        assertNull(ScoreQuery.staffTypeBlock(first(low), StaffType.SINGLE_TREBLE));
        Score asTreble = ok(setStaffType(low, 0, StaffType.SINGLE_TREBLE));
        assertEquals(events(low, 0, 0), events(asTreble, 0, 0));
        assertEquals(low, ok(setStaffType(asTreble, 0, StaffType.SINGLE_BASS)));

        // 和弦里每个音都算；两边一样多（C3 G3 | C4 E4）、或者一个音都没有：哪种都行
        Score even = score(treble(c(0, 480, 48, 55, 60, 64)));
        Score blank = EditorDefaults.blankScore();
        for (StaffType t : StaffType.values()) {
            assertNull(ScoreQuery.staffTypeBlock(first(even), t), "even " + t);
            assertNull(ScoreQuery.staffTypeBlock(first(blank), t), "blank " + t);
        }
        // 改成两行以后也一样按音数算
        Score g = ok(setStaffType(high, 0, StaffType.GRAND));
        assertEquals(ERR_STAFF_MOSTLY_HIGH, ScoreQuery.staffTypeBlock(first(g), StaffType.SINGLE_BASS));
        assertNull(ScoreQuery.staffTypeBlock(first(g), StaffType.SINGLE_TREBLE));
    }

    @Test
    void aTuneAboveMiddleCGoesToTheUpperStaff() {
        // 用户截图里的情况（友谊地久天长的开头 C4 F4 F4 A4 D5）
        Score treble = score(treble(c(0, 480, 60), c(480, 720, 65), c(1200, 240, 65), c(1440, 480, 69), c(1920, 480, 74)));
        Score g = ok(setStaffType(treble, 0, StaffType.GRAND));
        assertEquals(List.of(voice(0, c(0, 480, 60), c(480, 720, 65), c(1200, 240, 65), c(1440, 480, 69), c(1920, 480, 74))),
                first(g).voices());
        assertTrue(ScoreQuery.staffIsEmpty(first(g), 1));
        // 低音谱表改不了；回高音可以，内容不变
        assertKey(ERR_STAFF_MOSTLY_HIGH, () -> setStaffType(g, 0, StaffType.SINGLE_BASS));
        assertEquals(treble, ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE)));
    }

    @Test
    void aSingleLineIsNeverSplitHoweverLowOrWide() {
        // 高音谱表上的一条旋律：G3、B3 这些中央 C 以下的音也留在上面一行（用加线），下面一行空着
        Score tune = score(treble(c(0, 480, 67), c(480, 480, 60), c(960, 480, 59), c(1440, 480, 55), c(1920, 480, 64), c(2400, 480, 72)));
        assertEquals(first(tune).voices(), first(ok(setStaffType(tune, 0, StaffType.GRAND))).voices());
        // 低音谱表上的一条线：中央 C 以上的音也留在下面一行
        Score bass = score(part(StaffType.SINGLE_BASS, voice(0, c(0, 480, 43), c(480, 480, 60), c(960, 480, 65), c(1440, 480, 48))));
        assertEquals(List.of(voice(1, c(0, 480, 43), c(480, 480, 60), c(960, 480, 65), c(1440, 480, 48))),
                first(ok(setStaffType(bass, 0, StaffType.GRAND))).voices());
        // 同样四个音（两边一样多，高音、低音都能选）：写在高音谱表上的留在上面，写在低音谱表上的留在下面
        Score mid = score(treble(c(0, 480, 57), c(480, 480, 59), c(960, 480, 60), c(1440, 480, 62)));
        Score midBass = ok(setStaffType(mid, 0, StaffType.SINGLE_BASS));
        assertTrue(ScoreQuery.staffIsEmpty(first(ok(setStaffType(mid, 0, StaffType.GRAND))), 1));
        assertTrue(ScoreQuery.staffIsEmpty(first(ok(setStaffType(midBass, 0, StaffType.GRAND))), 0));
        // 跨两个多八度的分解和弦 F2 C3 A3 C4 F4 A4 C5 F4：一只手的一条线，一个音都不挪（按音高逐个分的旧做法会把低的几个挪下去）
        Score arpeggio = score(treble(c(0, 240, 41), c(240, 240, 48), c(480, 240, 57), c(720, 240, 60),
                c(960, 240, 65), c(1200, 240, 69), c(1440, 240, 72), c(1680, 240, 65)));
        Part wide = first(ok(setStaffType(arpeggio, 0, StaffType.GRAND)));
        assertEquals(first(arpeggio).voices(), wide.voices());
        assertTrue(ScoreQuery.staffIsEmpty(wide, 1));
        // 上下大跳的一条线（C6 C2 E6 E2）也是一条线
        Score leaps = score(treble(c(0, 480, 84), c(480, 480, 36), c(960, 480, 88), c(1440, 480, 40)));
        assertEquals(first(leaps).voices(), first(ok(setStaffType(leaps, 0, StaffType.GRAND))).voices());
        // 一只手的和弦（E3 G3 B3、G3 B3 D4）不拆
        Score chords = score(treble(c(0, 480, 52, 55, 59), c(480, 480, 55, 59, 62)));
        assertEquals(first(chords).voices(), first(ok(setStaffType(chords, 0, StaffType.GRAND))).voices());
        // 一只手的八度，上面的音用延音线拖过去、下面的音重新按（A3+A4、A3+A4、B3+B4）：也不拆
        ChordEvent tiedTop = new ChordEvent(0, 480, List.of(NotePitch.of(57), NotePitch.of(69).withTie(true)), 100, null, null);
        Score octaves = score(treble(tiedTop, c(480, 480, 57, 69), c(960, 480, 59, 71)));
        assertEquals(first(octaves).voices(), first(ok(setStaffType(octaves, 0, StaffType.GRAND))).voices());
        // 合回一行：还是原来那一条
        assertEquals(arpeggio, ok(setStaffType(setStaffType(arpeggio, 0, StaffType.GRAND), 0, StaffType.SINGLE_TREBLE)));
        assertEquals(bass, ok(setStaffType(setStaffType(bass, 0, StaffType.GRAND), 0, StaffType.SINGLE_BASS)));
    }

    @Test
    void aMelodyOverABassBecomesTwoStaves() {
        // 写在同一行上的两条旋律线：旋律 E5 D5 C5 D5，下面压着低音 C3、G2
        Voice melody = voice(0, c(0, 480, 76), c(480, 480, 74), c(960, 480, 72), c(1440, 480, 74));
        Score s = score(part(StaffType.SINGLE_TREBLE, melody, voice(0, c(0, 960, 48), c(960, 960, 43))));
        Part p = first(ok(setStaffType(s, 0, StaffType.GRAND)));
        assertEquals(List.of(melody, voice(1, c(0, 960, 48), c(960, 960, 43))), p.voices());
        // 合回一行：两条旋律线同时响、长短不同，合不成一条，还是原来那两条
        assertEquals(s, ok(setStaffType(setStaffType(s, 0, StaffType.GRAND), 0, StaffType.SINGLE_TREBLE)));
    }

    @Test
    void theMelodyStaysUpWhereItGoesLowerThanTheBassLayerDoesElsewhere() {
        // 第 1 小节旋律从 C5 一路下到 G3，低音是 C2；第 2 小节旋律在高处，低音那一层是 G3 B3 D4 的和弦。
        // 旋律的 G3 比第 2 小节低音层的 D4 还低，仍然是旋律：整条在上面一行
        Voice melody = voice(0, c(0, 480, 72), c(480, 480, 67), c(960, 480, 60), c(1440, 480, 55),
                c(1920, 480, 79), c(2400, 480, 76), c(2880, 480, 74), c(3360, 480, 72));
        Voice bass = voice(0, c(0, 1920, 36), c(1920, 1920, 55, 59, 62));
        Score s = score(part(StaffType.SINGLE_TREBLE, melody, bass));
        Part p = first(ok(setStaffType(s, 0, StaffType.GRAND)));
        assertEquals(List.of(melody, voice(1, c(0, 1920, 36), c(1920, 1920, 55, 59, 62))), p.voices());
    }

    @Test
    void aChordThatHoldsBothLayersIsSplitInTwo() {
        // C2 B3 C4 G5 一起按下：C2 是低音那一层，另外三个音在上面一层。拆成的两个和弦起点、时长、力度、时值写法都一样
        ChordEvent wide = new ChordEvent(0, 960, c(0, 960, 36, 59, 60, 79).pitches(), 77, null, H);
        Score s = score(treble(wide));
        Part fromTreble = first(ok(setStaffType(s, 0, StaffType.GRAND)));
        ChordEvent up = (ChordEvent) fromTreble.voices().get(0).events().get(0);
        ChordEvent down = (ChordEvent) fromTreble.voices().get(1).events().get(0);
        assertEquals(List.of(59, 60, 79), midis(up));
        assertEquals(List.of(36), midis(down));
        for (ChordEvent half : List.of(up, down)) {
            assertEquals(0, half.tick());
            assertEquals(960, half.duration());
            assertEquals(77, half.velocity());
            assertEquals(H, half.notated());
        }
        assertEquals(0, fromTreble.voices().get(0).staff());
        assertEquals(1, fromTreble.voices().get(1).staff());
        // 分层只看音，不看原来写在哪种谱表上：从低音谱表切过来结果一样
        Part fromBass = first(ok(setStaffType(ok(setStaffType(s, 0, StaffType.SINGLE_BASS)), 0, StaffType.GRAND)));
        assertEquals(fromTreble.voices(), fromBass.voices());
        // 合回一行：又是一个和弦
        assertEquals(s, ok(setStaffType(setStaffType(s, 0, StaffType.GRAND), 0, StaffType.SINGLE_TREBLE)));
    }

    @Test
    void tiesStayWithTheirNotes() {
        ChordEvent tied = new ChordEvent(0, 480, List.of(NotePitch.of(40).withTie(true), NotePitch.of(76).withTie(true)), 100, null, null);
        Score s = score(treble(tied, c(480, 480, 40, 76), c(960, 480, 62)));
        Score g = ok(setStaffType(s, 0, StaffType.GRAND));
        assertEquals(List.of(
                voice(0, new ChordEvent(0, 480, List.of(NotePitch.of(76).withTie(true)), 100, null, null), c(480, 480, 76), c(960, 480, 62)),
                voice(1, new ChordEvent(0, 480, List.of(NotePitch.of(40).withTie(true)), 100, null, null), c(480, 480, 40))),
                first(g).voices());
        assertEquals(s, ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE)));
    }

    /**
     * 直接试“分到两行”的机制（连音、休止、和弦拆开），用一条简单的规则代替分层：中央 C 以下的音去下行。
     * 返回上行、下行的事件。
     */
    private static List<List<Event>> splitBelowMiddleC(Event... events) {
        List<Event> upper = new ArrayList<>();
        List<Event> lower = new ArrayList<>();
        ScoreOps.splitAcrossStaves(List.of(events), (event, midi) -> midi < 60, false, upper, lower);
        return List.of(upper, lower);
    }

    /** 上、下两行合回一行（高音谱表）得到的那条旋律线。 */
    private static Score mergedBack(List<List<Event>> staves) {
        Score g = score(part(StaffType.GRAND, new Voice(0, staves.get(0)), new Voice(1, staves.get(1))));
        return ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE));
    }

    @Test
    void aTripletOnBothSidesIsKeptWholeOnBothStaves() {
        // 一组三连音 C6 C2 E6：上行是 C6、休止、E6，下行是休止、C2、休止
        Event[] line = {c(0, 480, 62), t3(480, 84), t3(640, 36), t3(800, 88), c(960, 480, 40)};
        List<List<Event>> staves = splitBelowMiddleC(line);
        assertEquals(List.of(c(0, 480, 62), t3(480, 84), r3(640), t3(800, 88)), staves.get(0));
        assertEquals(List.of(r3(480), t3(640, 36), r3(800), c(960, 480, 40)), staves.get(1));
        // 合回一行：还是原来那一组三连音
        assertEquals(score(treble(line)), mergedBack(staves));
    }

    @Test
    void aTripletOnOneSideLeavesNothingOnTheOther() {
        // 组里本来就有一个休止；有音的位置都很高
        List<List<Event>> staves = splitBelowMiddleC(t3(0, 84), r3(160), t3(320, 72, 79), c(480, 480, 36));
        assertEquals(List.of(t3(0, 84), r3(160), t3(320, 72, 79)), staves.get(0));
        assertEquals(List.of(c(480, 480, 36)), staves.get(1));
        // 和弦跨两边的三连音：两边各一组
        List<List<Event>> wide = splitBelowMiddleC(t3(0, 36, 84), t3(160, 38), t3(320, 86));
        assertEquals(List.of(t3(0, 84), r3(160), t3(320, 86)), wide.get(0));
        assertEquals(List.of(t3(0, 36), t3(160, 38), r3(320)), wide.get(1));
    }

    @Test
    void anExplicitRestFollowsTheNoteBeforeIt() {
        RestEvent early = RestEvent.of(0, 480);
        RestEvent afterLow = RestEvent.of(960, 480);
        RestEvent afterHigh = RestEvent.of(1920, 480);
        List<List<Event>> staves = splitBelowMiddleC(early, c(480, 480, 40), afterLow, c(1440, 480, 80), afterHigh);
        assertEquals(List.of(early, c(1440, 480, 80), afterHigh), staves.get(0));
        assertEquals(List.of(c(480, 480, 40), afterLow), staves.get(1));
    }

    @Test
    void everyVoiceIsSplitOnItsOwn() {
        // 两条旋律线：第一条全在上面一层；第二条先是低音 E2，再到高处的 G5
        Score s = score(part(StaffType.SINGLE_TREBLE, voice(0, c(0, 960, 72), c(960, 960, 76)), voice(0, c(0, 480, 40), c(480, 480, 79))));
        Part p = first(ok(setStaffType(s, 0, StaffType.GRAND)));
        assertEquals(List.of(voice(0, c(0, 960, 72), c(960, 960, 76)), voice(0, c(480, 480, 79)), voice(1, c(0, 480, 40))), p.voices());
        assertEquals(0, ScoreQuery.voiceOfStaff(p, 0));
        assertEquals(2, ScoreQuery.voiceOfStaff(p, 1));
        // 没有音的那条不留；两行上的音还是原来那些
        assertEquals(notes(first(s)), notes(p));
    }

    @Test
    void anyPartSurvivesBothStaffChanges() {
        // 随手乱写的声部（一到三条旋律线，单音、和弦、空拍、写出来的休止、三连音、延音线，音域有宽有窄）：
        // 改成两行不出错、乐谱合法、一个音都不多不少；能改回一行的改回去，音还是那些
        java.util.Random random = new java.util.Random(52L);
        int[] lengths = {240, 240, 480, 480, 960, 1920};
        int split = 0;
        for (int round = 0; round < 300; round++) {
            int voiceCount = 1 + random.nextInt(3);
            List<Voice> voices = new ArrayList<>();
            for (int v = 0; v < voiceCount; v++) {
                int center = 36 + random.nextInt(50);
                int spread = 2 + random.nextInt(18);
                List<Event> events = new ArrayList<>();
                for (int bar = 0; bar < 6; bar++) {
                    int at = bar * 1920;
                    int end = at + 1920;
                    while (at < end) {
                        int length = lengths[random.nextInt(lengths.length)];
                        while (at + length > end || (at - bar * 1920) % length != 0) {
                            length /= 2;
                        }
                        int kind = random.nextInt(10);
                        if (kind == 0 && length == 480) {
                            // 一组八分三连音：三个位置各是一个音或者组里的休止，至少一个音
                            int rest = random.nextInt(4); // 3 = 没有休止
                            for (int k = 0; k < 3; k++) {
                                int pitch = Math.max(28, Math.min(100, center + random.nextInt(2 * spread + 1) - spread));
                                events.add(k == rest ? r3(at + 160 * k) : t3(at + 160 * k, pitch));
                            }
                        } else if (kind == 1) {
                            events.add(RestEvent.of(at, length)); // 写出来的休止
                        } else if (kind > 2) {
                            java.util.TreeSet<Integer> pitches = new java.util.TreeSet<>();
                            for (int k = 1 + random.nextInt(3); k > 0; k--) {
                                pitches.add(Math.max(28, Math.min(100, center + random.nextInt(2 * spread + 1) - spread)));
                            }
                            events.add(c(at, length, pitches.stream().mapToInt(Integer::intValue).toArray()));
                        } // kind == 2：空着
                        at += length;
                    }
                }
                // 相邻两个事件里相同的音，有时用延音线连起来
                for (int i = 0; i + 1 < events.size(); i++) {
                    if (!(events.get(i) instanceof ChordEvent a) || !(events.get(i + 1) instanceof ChordEvent b)) continue;
                    if (a.endTick() != b.tick() || random.nextInt(3) > 0) continue;
                    List<NotePitch> tied = new ArrayList<>();
                    for (NotePitch np : a.pitches()) {
                        tied.add(midis(b).contains(np.midi()) ? np.withTie(true) : np);
                    }
                    events.set(i, new ChordEvent(a.tick(), a.duration(), tied, a.velocity(), a.tuplet(), a.notated()));
                }
                if (events.stream().anyMatch(e -> e instanceof ChordEvent)) voices.add(new Voice(0, events));
            }
            if (voices.isEmpty()) continue;
            StaffType home = random.nextBoolean() ? StaffType.SINGLE_TREBLE : StaffType.SINGLE_BASS;
            Score before = score(new Part("p", 0, home, voices));
            assertEquals(List.of(), before.validate(), "round " + round + ": the random part itself");
            Score grand = ok(setStaffType(before, 0, StaffType.GRAND));
            assertEquals(notes(first(before)), notes(first(grand)), "round " + round + " as two staves");
            if (!ScoreQuery.staffIsEmpty(first(grand), 0) && !ScoreQuery.staffIsEmpty(first(grand), 1)) split++;
            if (ScoreQuery.staffTypeBlock(first(grand), StaffType.SINGLE_TREBLE) == null) {
                Score back = ok(setStaffType(grand, 0, StaffType.SINGLE_TREBLE));
                // 两条旋律线上重复的同一个音合回一行时只留一个，所以比的是“有哪些音”
                assertEquals(new java.util.TreeSet<>(notes(first(before))), new java.util.TreeSet<>(notes(first(back))), "round " + round + " back on one staff");
            }
        }
        assertTrue(split > 10, "some of the random parts do have two layers: " + split);
    }

    // ---------------- 两行合回一行 ----------------

    @Test
    void twoStavesThatTakeTurnsBecomeOneLine() {
        // 右手、左手轮流：合成一条旋律线；同一起点、同样长的合成一个和弦
        Score g = score(part(StaffType.GRAND,
                voice(0, c(0, 480, 72), c(960, 480, 76), c(1440, 480, 79)),
                voice(1, c(480, 480, 48), c(1440, 480, 43))));
        Score t = ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE));
        assertEquals(List.of(voice(0, c(0, 480, 72), c(480, 480, 48), c(960, 480, 76), c(1440, 480, 43, 79))), first(t).voices());
        assertEquals(notes(first(g)), notes(first(t)));
    }

    @Test
    void twoStavesThatSoundTogetherStayTwoVoicesOnOneStaff() {
        // 左手一个长音，右手四个短音：合不成一条，作为同一行上的两条旋律线留着
        Score g = score(part(StaffType.GRAND,
                voice(0, c(0, 480, 72), c(480, 480, 74), c(960, 480, 76), c(1440, 480, 77)),
                voice(1, c(0, 1920, 48))));
        Score t = ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE));
        assertEquals(List.of(voice(0, c(0, 480, 72), c(480, 480, 74), c(960, 480, 76), c(1440, 480, 77)), voice(0, c(0, 1920, 48))),
                first(t).voices());
        // 再改成两行：各回各的行
        assertEquals(g, ok(setStaffType(t, 0, StaffType.GRAND)));
    }

    @Test
    void aGrandStaffWithOnlyOneStaffUsedBecomesEitherClef() {
        // 只有下面一行有音（都很低）：改成低音、高音都可以
        Score lowerOnly = score(part(StaffType.GRAND, voice(0), voice(1, c(0, 480, 48)), voice(1, c(480, 480, 50))));
        assertEquals(List.of(voice(0, c(0, 480, 48)), voice(0, c(480, 480, 50))), first(ok(setStaffType(lowerOnly, 0, StaffType.SINGLE_BASS))).voices());
        assertEquals(List.of(voice(0, c(0, 480, 48)), voice(0, c(480, 480, 50))), first(ok(setStaffType(lowerOnly, 0, StaffType.SINGLE_TREBLE))).voices());
        // 高的音被写在了下面一行（旧版本留下的样子）：改成高音就回到正常；低音不行
        Score wrongStaff = score(part(StaffType.GRAND, voice(1, c(0, 480, 72), c(480, 480, 76))));
        assertEquals(List.of(voice(0, c(0, 480, 72), c(480, 480, 76))), first(ok(setStaffType(wrongStaff, 0, StaffType.SINGLE_TREBLE))).voices());
        assertKey(ERR_STAFF_MOSTLY_HIGH, () -> setStaffType(wrongStaff, 0, StaffType.SINGLE_BASS));
    }

    @Test
    void mergingDropsAPlainRestThatIsInTheWay() {
        RestEvent rest = RestEvent.of(0, 960);
        RestEvent free = RestEvent.of(1440, 480);
        Score g = score(part(StaffType.GRAND, voice(0, rest, c(960, 480, 72), free), voice(1, c(0, 480, 60), c(480, 480, 62))));
        Score t = ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE));
        assertEquals(List.of(voice(0, c(0, 480, 60), c(480, 480, 62), c(960, 480, 72), free)), first(t).voices());
    }

    @Test
    void mergingKeepsSeparateTripletsSeparate() {
        // 上行、下行各有一组三连音，编号相同、一前一后：合到一行后还是两组
        Score g = score(part(StaffType.GRAND, voice(0, t3(0, 72), t3(160, 74), t3(320, 76)), voice(1, t3(480, 48), t3(640, 50), t3(800, 52))));
        Part p = first(ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE)));
        assertEquals(1, p.voices().size());
        List<Event> es = p.voices().get(0).events();
        assertEquals(6, es.size());
        assertEquals(TRIPLET, es.get(0).tuplet());
        assertEquals(es.get(0).tuplet(), es.get(2).tuplet());
        assertEquals(es.get(3).tuplet(), es.get(5).tuplet());
        assertNotEquals(es.get(0).tuplet(), es.get(3).tuplet(), "the second group gets a number of its own");
        assertEquals(notes(first(g)), notes(p));
        // 三连音碰上同一时间的普通音：合不成一条，两条都留着
        Score clash = score(part(StaffType.GRAND, voice(0, t3(0, 72), t3(160, 74), t3(320, 76)), voice(1, c(0, 480, 60))));
        assertEquals(2, first(ok(setStaffType(clash, 0, StaffType.SINGLE_TREBLE))).voices().size());
    }

    @Test
    void tooManyVoicesCannotBeMerged() {
        // 上下各三条互相合不成的旋律线：一行最多 4 条，放不下
        Voice[] vs = new Voice[6];
        for (int i = 0; i < 3; i++) {
            vs[i] = voice(0, c(0, 480, 72 + i), c(480, 480, 74 + i));
            vs[3 + i] = voice(1, c(0, 960, 84 + i));
        }
        Score g = score(part(StaffType.GRAND, vs));
        assertEquals(ERR_STAFF_NOT_EMPTY, ScoreQuery.staffTypeBlock(first(g), StaffType.SINGLE_TREBLE));
        assertKey(ERR_STAFF_NOT_EMPTY, () -> setStaffType(g, 0, StaffType.SINGLE_TREBLE));
        assertKey(ERR_STAFF_MOSTLY_HIGH, () -> setStaffType(g, 0, StaffType.SINGLE_BASS));
    }

    @Test
    void emptyGrandToEitherAndEmptyVoicesDropped() {
        Score g = score(part(StaffType.GRAND, voice(0), voice(1)));
        Score t = ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE));
        assertTrue(t.parts().get(0).voices().isEmpty());
        Score b = ok(setStaffType(g, 0, StaffType.SINGLE_BASS));
        assertTrue(b.parts().get(0).voices().isEmpty());
        Score blank = EditorDefaults.blankScore();
        Score bb = ok(setStaffType(blank, 0, StaffType.SINGLE_BASS));
        assertTrue(bb.parts().get(0).voices().isEmpty());
        // 没有旋律线也能放音符
        Score n = ok(putNote(bb, 0, 0, 0, Q, 48, null, 100));
        assertEquals(List.of(voice(0, c(0, 480, 48))), n.parts().get(0).voices());
        // 空的两行谱表，两行都能直接放音符
        Score two = ok(setStaffType(blank, 0, StaffType.GRAND));
        Score low = ok(putNote(two, 0, 1, 0, Q, 48, null, 100));
        assertEquals(1, low.parts().get(0).voices().get(0).staff());
        assertKey(ERR_PART_OUT_OF_RANGE, () -> setStaffType(g, 1, StaffType.GRAND));
    }

    @Test
    void presetPartsKeepEveryNoteThroughBothStaffChanges() {
        // 随 mod 发的每一首：每个声部改成两行再改回来，音一个不少；单行的声部都是一层，改回来和原来一模一样
        for (String id : PresetIds.all()) {
            Score tune = PresetScores.get(id);
            for (int i = 0; i < tune.parts().size(); i++) {
                Part before = tune.parts().get(i);
                Score g = ok(setStaffType(tune, i, StaffType.GRAND));
                assertEquals(notes(before), notes(g.parts().get(i)), id + " part " + i + " as two staves");
                // 高音谱表一定回得去；低音谱表要看内容
                assertNull(ScoreQuery.staffTypeBlock(g.parts().get(i), StaffType.SINGLE_TREBLE), id + " part " + i);
                for (StaffType single : List.of(StaffType.SINGLE_TREBLE, StaffType.SINGLE_BASS)) {
                    if (ScoreQuery.staffTypeBlock(g.parts().get(i), single) != null) continue;
                    Score back = ok(setStaffType(g, i, single));
                    assertEquals(notes(before), notes(back.parts().get(i)), id + " part " + i + " back on " + single);
                    if (single == before.staffType()) assertEquals(before, back.parts().get(i), id + " part " + i + " is the same again");
                }
            }
        }
        // 友谊地久天长：旋律整条在上行，改不成低音谱表；大提琴整条在下行
        Score tune = PresetScores.get("auld_lang_syne");
        assertEquals(ERR_STAFF_MOSTLY_HIGH, ScoreQuery.staffTypeBlock(tune.parts().get(0), StaffType.SINGLE_BASS));
        Score g = ok(setStaffType(tune, 0, StaffType.GRAND));
        assertTrue(ScoreQuery.staffIsEmpty(g.parts().get(0), 1), "the melody stays on the upper staff");
        assertEquals(tune, ok(setStaffType(g, 0, StaffType.SINGLE_TREBLE)));
        int bass = tune.parts().size() - 1;
        assertTrue(ScoreQuery.staffIsEmpty(ok(setStaffType(tune, bass, StaffType.GRAND)).parts().get(bass), 0), "the bass stays on the lower staff");
    }

    // ---------------- 全曲设置 ----------------

    @Test
    void setKey() {
        Score s = score(treble(c(0, 480, 66)));
        Score r = ok(ScoreOps.setKey(s, 2));
        assertEquals(2, r.keySigs().fifthsAt(0));
        assertEquals(2, r.keySigs().fifthsAt(100 * BAR));
        assertEquals(s.parts(), r.parts());
        assertSame(r, ScoreOps.setKey(r, 2));
        assertSame(s, ScoreOps.setKey(s, 0));
        assertEquals(KeySigMap.C_MAJOR, ok(ScoreOps.setKey(r, 0)).keySigs());
        assertEquals(-7, ok(ScoreOps.setKey(s, -7)).keySigs().fifthsAt(0));
        assertEquals(7, ok(ScoreOps.setKey(s, 7)).keySigs().fifthsAt(0));
        assertKey(ERR_KEY_OUT_OF_RANGE, () -> ScoreOps.setKey(s, 8));
        assertKey(ERR_KEY_OUT_OF_RANGE, () -> ScoreOps.setKey(s, -8));
        // 多个调号 → 合成一个
        Score multi = new Score(s.meta(), s.tempo(), s.timeSigs(),
                new KeySigMap(List.of(new KeySigMap.Change(0, 1), new KeySigMap.Change(BAR, 3))), s.parts());
        Score m = ok(ScoreOps.setKey(multi, 1));
        assertEquals(List.of(new KeySigMap.Change(0, 1)), m.keySigs().changes());
        // 只在后面才变调 → 不算"全曲一个值"
        Score late = new Score(s.meta(), s.tempo(), s.timeSigs(),
                new KeySigMap(List.of(new KeySigMap.Change(BAR, 2))), s.parts());
        assertEquals(List.of(new KeySigMap.Change(0, 2)), ok(ScoreOps.setKey(late, 2)).keySigs().changes());
    }

    @Test
    void setTimeSignature() {
        Score s = score(treble(c(1440, 960, 60)));
        Score r = ok(ScoreOps.setTimeSignature(s, 6, 8));
        assertEquals(List.of(new TimeSigMap.Change(0, 6, 8)), r.timeSigs().changes());
        assertEquals(s.parts(), r.parts());
        assertSame(s, ScoreOps.setTimeSignature(s, 4, 4));
        assertSame(r, ScoreOps.setTimeSignature(r, 6, 8));
        for (int den : new int[]{2, 4, 8, 16}) ok(ScoreOps.setTimeSignature(s, 12, den));
        ok(ScoreOps.setTimeSignature(s, 1, 4));
        assertKey(ERR_TIME_SIG_INVALID, () -> ScoreOps.setTimeSignature(s, 0, 4));
        assertKey(ERR_TIME_SIG_INVALID, () -> ScoreOps.setTimeSignature(s, 13, 4));
        assertKey(ERR_TIME_SIG_INVALID, () -> ScoreOps.setTimeSignature(s, 4, 1));
        assertKey(ERR_TIME_SIG_INVALID, () -> ScoreOps.setTimeSignature(s, 4, 3));
        assertKey(ERR_TIME_SIG_INVALID, () -> ScoreOps.setTimeSignature(s, 4, 32));
        Score multi = new Score(s.meta(), s.tempo(),
                new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(2, 3, 4))), s.keySigs(), s.parts());
        assertEquals(TimeSigMap.COMMON, ok(ScoreOps.setTimeSignature(multi, 4, 4)).timeSigs());
    }

    @Test
    void setTempo() {
        Score s = score(treble());
        Score r = ok(ScoreOps.setTempo(s, 9000));
        assertEquals(TempoMap.constant(9000), r.tempo());
        assertSame(r, ScoreOps.setTempo(r, 9000));
        assertSame(s, ScoreOps.setTempo(s, 12000));
        ok(ScoreOps.setTempo(s, 2000));
        ok(ScoreOps.setTempo(s, 30000));
        assertKey(ERR_TEMPO_OUT_OF_RANGE, () -> ScoreOps.setTempo(s, 1999));
        assertKey(ERR_TEMPO_OUT_OF_RANGE, () -> ScoreOps.setTempo(s, 30001));
        Score ramp = new Score(s.meta(), TempoMap.builder().point(0, 12000).ramp(BAR, 2 * BAR, 12000, 6000).build(),
                s.timeSigs(), s.keySigs(), s.parts());
        assertEquals(TempoMap.constant(12000), ok(ScoreOps.setTempo(ramp, 12000)).tempo());
    }

    @Test
    void setTitle() {
        Score s = score(treble());
        Score r = ok(ScoreOps.setTitle(s, "月光"));
        assertEquals("月光", r.meta().title());
        assertEquals(s.meta().version(), r.meta().version());
        assertEquals(s.meta().author(), r.meta().author());
        assertSame(r, ScoreOps.setTitle(r, "月光"));
        assertEquals("", ok(ScoreOps.setTitle(s, null)).meta().title());
    }
}
