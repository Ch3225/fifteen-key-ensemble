package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 预置乐谱（小星星、友谊地久天长）和 {@link PresetScores} 解析器的测试。 */
class PresetScoresTest {
    private static final int EIGHTH = Score.PPQ / 2;

    // ---- 旋律：独立用 MIDI 号 + 八分音符数 编码（C4 = 60），与数据文件的音名写法无关。
    private static final int[][] TWINKLE_ONCE = {
            {72, 2}, {72, 2}, {79, 2}, {79, 2}, {81, 2}, {81, 2}, {79, 4},
            {77, 2}, {77, 2}, {76, 2}, {76, 2}, {74, 2}, {74, 2}, {72, 4},
            {79, 2}, {79, 2}, {77, 2}, {77, 2}, {76, 2}, {76, 2}, {74, 4},
            {79, 2}, {79, 2}, {77, 2}, {77, 2}, {76, 2}, {76, 2}, {74, 4},
            {72, 2}, {72, 2}, {79, 2}, {79, 2}, {81, 2}, {81, 2}, {79, 4},
            {77, 2}, {77, 2}, {76, 2}, {76, 2}, {74, 2}, {74, 2}, {72, 4},
    };
    // F 大调；开头 1 拍弱起（C4）。数字 = {MIDI, 八分音符数}。
    private static final int[][] AULD_ONCE = {
            {60, 2},
            {65, 3}, {65, 1}, {65, 2}, {69, 2}, {67, 3}, {65, 1}, {67, 2}, {69, 2},
            {65, 3}, {65, 1}, {69, 2}, {72, 2}, {74, 6}, {74, 2},
            {72, 3}, {69, 1}, {69, 2}, {65, 2}, {67, 3}, {65, 1}, {67, 2}, {69, 2},
            {65, 3}, {62, 1}, {62, 2}, {60, 2}, {65, 6}, {74, 2},
            {72, 3}, {69, 1}, {69, 2}, {65, 2}, {67, 3}, {65, 1}, {67, 2}, {74, 2},
            {72, 3}, {69, 1}, {69, 2}, {72, 2}, {74, 6}, {74, 2},
            {72, 3}, {69, 1}, {69, 2}, {65, 2}, {67, 3}, {65, 1}, {67, 2}, {69, 1}, {67, 1},
            {65, 3}, {62, 1}, {62, 2}, {60, 2}, {65, 6},
    };

    // 旋律弹两遍（整段含弱起重复一次）。
    private static final int[][] TWINKLE = twice(TWINKLE_ONCE);
    private static final int[][] AULD_LANG_SYNE = twice(AULD_ONCE);

    private static int[][] twice(int[][] a) {
        int[][] r = new int[a.length * 2][];
        for (int i = 0; i < r.length; i++) r[i] = a[i % a.length];
        return r;
    }

    private static final Map<String, int[]> EXPECTED_INSTRUMENTS = Map.of(
            "twinkle", new int[]{14, 9, 1, 17, 18},
            "auld_lang_syne", new int[]{9, 11, 14, 17, 10});

    @Test
    void instrumentTableMatchesMusicMaker() {
        List<PresetScores.InstrumentInfo> l = PresetScores.instruments();
        assertEquals(22, l.size());
        for (int i = 0; i < l.size(); i++) assertEquals(i, l.get(i).index());
        assertEquals("xercamusic:piano", l.get(14).itemId());
        assertEquals(21, l.get(14).minMidi());
        assertEquals(116, l.get(14).maxMidi());
        assertEquals(33, l.get(9).minMidi());   // 小提琴 octave 1..5
        assertEquals(92, l.get(9).maxMidi());
        assertEquals(21, l.get(10).minMidi());  // 大提琴 octave 0..6
        assertEquals(104, l.get(10).maxMidi());
        assertEquals(33, l.get(18).minMidi());  // 贝斯 octave 1..4
        assertEquals(80, l.get(18).maxMidi());
        assertNull(PresetScores.instrument("xercamusic:nothing"));
    }

    @Test
    void builtinScoresLoadAndAreValid() {
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            assertEquals(List.of(), s.validate(), id);
            assertEquals(5, s.parts().size(), id);
            assertFalse(s.meta().title().isEmpty());
            int[] ins = EXPECTED_INSTRUMENTS.get(id);
            for (int i = 0; i < 5; i++) assertEquals(ins[i], s.parts().get(i).defaultInstrument(), id + " part " + i);
            assertEquals(StaffType.SINGLE_TREBLE, s.parts().get(0).staffType());
            assertEquals(StaffType.SINGLE_BASS, s.parts().get(4).staffType());
        }
        assertEquals("Ah! vous dirai-je, maman", PresetScores.get("twinkle").meta().title());
        assertEquals("Auld Lang Syne", PresetScores.get("auld_lang_syne").meta().title());
    }

    @Test
    void roundTripThroughCodec() {
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            assertEquals(s, ScoreCodec.decode(ScoreCodec.encode(s)), id);
        }
    }

    @Test
    void everyNoteInsideItsInstrumentRange() {
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            for (Part p : s.parts()) {
                PresetScores.InstrumentInfo ins = PresetScores.instruments().get(p.defaultInstrument());
                for (Voice v : p.voices()) {
                    for (Event e : v.events()) {
                        if (e instanceof ChordEvent c) {
                            for (NotePitch np : c.pitches()) {
                                assertTrue(np.midi() >= ins.minMidi() && np.midi() <= ins.maxMidi(),
                                        id + " " + p.name() + " midi " + np.midi() + " outside " + ins);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void twinkleMelodyIsTheTraditionalTune() {
        Score s = PresetScores.get("twinkle");
        assertMelody(s, TWINKLE, 0);
        assertEquals(10000, s.tempo().initialBpm100());
        assertEquals(0, s.keySigs().fifthsAt(0));
        assertEquals(25 * 4 * Score.PPQ, s.endTick()); // 24 小节 + 结尾留的一个空小节
    }

    @Test
    void auldLangSyneMelodyIsTheTraditionalTune() {
        Score s = PresetScores.get("auld_lang_syne");
        assertMelody(s, AULD_LANG_SYNE, 0);
        assertEquals(8000, s.tempo().initialBpm100());
        assertEquals(-1, s.keySigs().fifthsAt(0));
        // 弱起小节 1 拍（Score 级 pickupTicks，没有假的 1/4 拍号），整小节 4/4 从 tick 480 开始
        assertEquals(Score.PPQ, s.pickupTicks());
        assertEquals(Score.PPQ, s.timeSigs().measureStartTick(1));
        assertEquals(Score.PPQ + 33 * 4 * Score.PPQ, s.endTick()); // 弱起 + 32 小节 + 结尾留的一个空小节
        assertEquals(1, s.timeSigs().changes().size());
        assertEquals(4, s.timeSigs().changes().get(0).num());
        assertEquals(4, s.timeSigs().changes().get(0).den());
    }

    @Test
    void harmonyPartsStartTogetherAndDoNotOutlastMelody() {
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            int melodyEnd = lastEnd(s.parts().get(0));
            for (int i = 1; i < 5; i++) {
                assertEquals(melodyEnd, lastEnd(s.parts().get(i)), id + " part " + i + " ends with the melody");
            }
        }
    }

    // ---------------------------------------------------------------- 解析器错误信息

    private static String minimal(String ins, String bars) {
        return "{\n \"title\": \"t\",\n \"bpm\": 100,\n \"parts\": [\n  {\n   \"instrument\": \"" + ins
                + "\",\n   \"bars\": [" + bars + "]\n  }\n ]\n}\n";
    }

    @Test
    void triplets() {
        Score s = PresetScores.parse(minimal("xercamusic:piano", "\"C5/8t C5/8t C5/8t C5/4 D5/4t E5/8t F5/4\""), "ok.json");
        List<Event> ev = s.parts().get(0).voices().get(0).events();
        int[] ticks = {0, 160, 320, 480, 960, 1280, 1440};
        int[] durs = {160, 160, 160, 480, 320, 160, 480};
        Integer[] group = {0, 0, 0, null, 1, 1, null};
        for (int i = 0; i < 7; i++) {
            ChordEvent c = (ChordEvent) ev.get(i);
            assertEquals(ticks[i], c.tick(), "tick " + i);
            assertEquals(durs[i], c.duration(), "duration " + i);
            assertEquals(group[i], c.tuplet() == null ? null : (Integer) c.tuplet().groupId(), "group " + i);
        }
        assertEquals(List.of(), s.validate());
        PresetFormatException e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:piano", "\"C5/8t C5/8t C5/4 r/2\""), "bad.json"));
        assertTrue(e.getMessage().contains("incomplete"), e.getMessage());
    }

    @Test
    void minimalScoreParses() {
        Score s = PresetScores.parse(minimal("xercamusic:piano", "\"C4/4 D4/4 E4/2\", \"r/1\""), "m.json");
        assertEquals(8 * Score.PPQ, s.endTick()); // 结尾的整小节休止算进曲长
        assertEquals(List.of(60, 62, 64), pitches(s.parts().get(0)));
    }

    @Test
    void trailingRestBarsCountTowardsLength() {
        // 结尾的整小节休止存成一个显式休止，算进曲长；不满一小节的结尾休止不存
        Score s = PresetScores.parse(minimal("xercamusic:piano", "\"C4/2 r/2\", \"r/1\", \"r/1\""), "m.json");
        List<Event> ev = s.parts().get(0).voices().get(0).events();
        assertEquals(2, ev.size());
        assertEquals(RestEvent.of(4 * Score.PPQ, 8 * Score.PPQ), ev.get(1));
        assertEquals(12 * Score.PPQ, s.playEndTick());
        assertEquals(List.of(), s.validate());
        Score t = PresetScores.parse(minimal("xercamusic:piano", "\"C4/1\", \"C4/2 r/2\""), "m.json");
        assertEquals(2, t.parts().get(0).voices().get(0).events().size());
        assertEquals(8 * Score.PPQ, t.playEndTick());
    }

    private static String twoStaves(String staffLine, String bars, String lower) {
        return "{\n \"title\": \"t\",\n \"bpm\": 100,\n \"parts\": [\n  {\n   \"instrument\": \"xercamusic:piano\",\n   " + staffLine
                + "\"bars\": [" + bars + "]" + (lower == null ? "" : ",\n   \"lower\": [" + lower + "]") + "\n  }\n ]\n}\n";
    }

    private static List<Integer> pitchesOn(Part p, int staff) {
        List<Integer> out = new ArrayList<>();
        for (Voice v : p.voices()) {
            if (v.staff() != staff) continue;
            for (Event e : v.events()) {
                if (e instanceof ChordEvent c) c.pitches().forEach(n -> out.add(n.midi()));
            }
        }
        return out;
    }

    @Test
    void twoStavesAreWrittenByTheArrangerNotSplitByPitch() {
        String grand = "\"staff\": \"grand\",\n   ";
        // 上面一行有个 F3，下面一行有个比它高的 A3：哪个音在哪一行由文件说了算（决策 #51）
        Score s = PresetScores.parse(twoStaves(grand, "\"r/8 F3/8 D4/4 r/2\", \"r/1\"", "\"A3/8 r/8 r/4 r/2\", \"r/1\""), "g.json");
        Part p = s.parts().get(0);
        assertEquals(StaffType.GRAND, p.staffType());
        assertEquals(2, p.voices().size());
        assertEquals(List.of(53, 62), pitchesOn(p, 0));
        assertEquals(List.of(57), pitchesOn(p, 1));
        assertEquals(List.of(), s.validate());
        assertEquals(8 * Score.PPQ, s.playEndTick()); // 结尾的整小节休止照样算进曲长
        // 有一行只有休止也可以：那一行就没有旋律线
        Score upperOnly = PresetScores.parse(twoStaves(grand, "\"C5/1\"", "\"r/1\""), "g.json");
        assertEquals(List.of(72), pitchesOn(upperOnly.parts().get(0), 0));
        assertEquals(List.of(), pitchesOn(upperOnly.parts().get(0), 1));
        assertEquals(List.of(), upperOnly.validate());

        PresetFormatException e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(twoStaves(grand, "\"C5/1\"", null), "bad.json"));
        assertTrue(e.getMessage().contains("needs \"lower\""), e.getMessage());
        e = assertThrows(PresetFormatException.class, () -> PresetScores.parse(twoStaves("", "\"C5/1\"", "\"C3/1\""), "bad.json"));
        assertTrue(e.getMessage().contains("only for"), e.getMessage());
        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(twoStaves(grand, "\"C5/1\", \"C5/1\"", "\"C3/1\""), "bad.json"));
        assertTrue(e.getMessage().contains("same number of bars"), e.getMessage());
        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(twoStaves(grand, "\"C5/1\"", "\"C3/1 C3/4\""), "bad.json"));
        assertTrue(e.getMessage().contains("(lower staff) bar 1") && e.getMessage().contains("overflows"), e.getMessage());
        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(twoStaves("\"staff\": \"alto\",\n   ", "\"C5/1\"", null), "bad.json"));
        assertTrue(e.getMessage().contains("\"grand\""), e.getMessage());
    }

    @Test
    void wideAccompanimentsUseTwoStavesByRole() {
        // 友谊地久天长的钢琴：下面一行只有每组分解和弦的低音（一次一个音），分解和弦留在上面一行，哪怕比低音还低
        Part piano = PresetScores.get("auld_lang_syne").parts().get(2);
        assertEquals("Piano", piano.name());
        assertEquals(StaffType.GRAND, piano.staffType());
        List<Integer> up = pitchesOn(piano, 0);
        List<Integer> low = pitchesOn(piano, 1);
        assertEquals(68, low.size());
        assertEquals(186, up.size());
        int lowestUp = up.stream().mapToInt(Integer::intValue).min().getAsInt();
        int highestLow = low.stream().mapToInt(Integer::intValue).max().getAsInt();
        assertEquals(53, lowestUp, "F3 inside a broken chord stays on the upper staff");
        assertEquals(57, highestLow, "A3 as the bass of a group is on the lower staff");
        assertTrue(lowestUp < highestLow, "the staff follows the role of a note, not its pitch");
        // 天鹅湖的竖琴：下面一行是每组的根音和它上面的五度
        Part harp = PresetScores.get("swan_lake").parts().get(2);
        assertEquals("Harp", harp.name());
        assertEquals(StaffType.GRAND, harp.staffType());
        assertEquals(List.of(47, 54), pitchesOn(harp, 1).subList(0, 2)); // B2 F#3
        assertEquals(List.of(59, 62), pitchesOn(harp, 0).subList(0, 2)); // B3 D4
        assertEquals(303, pitchesOn(harp, 0).size() + pitchesOn(harp, 1).size());
        // 铃儿响叮当的吉他伴奏：“低音 + 和弦”，单个的低音（G2～D3）在下面一行，和弦在上面一行；
        // 最后那个带低音的四音和弦拆成两行，同时响
        Part guitar = PresetScores.get("jingle_bells").parts().get(3);
        assertEquals("Accompaniment", guitar.name());
        assertEquals(StaffType.GRAND, guitar.staffType());
        assertEquals(96, pitchesOn(guitar, 1).size());
        assertEquals(378, pitchesOn(guitar, 0).size());
        assertTrue(pitchesOn(guitar, 1).stream().allMatch(m -> m <= 50), "only the bass notes are on the lower staff");
        assertTrue(pitchesOn(guitar, 0).stream().allMatch(m -> m >= 57), "the chords are on the upper staff");
    }

    @Test
    void errorsCarryFileAndLine() {
        PresetFormatException e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:kazoo", "\"C4/1\""), "bad.json"));
        assertTrue(e.getMessage().startsWith("bad.json:6:"), e.getMessage());
        assertTrue(e.getMessage().contains("unknown instrument"), e.getMessage());
        assertEquals("bad.json", e.source());
        assertEquals(6, e.line());

        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:piano", "\"C4/4 D4/4\", \"C4/1\""), "bad.json"));
        assertTrue(e.getMessage().contains("bar 1") && e.getMessage().contains("short"), e.getMessage());
        assertEquals(7, e.line());

        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:piano", "\"C4/2 D4/2 E4/4\""), "bad.json"));
        assertTrue(e.getMessage().contains("overflows"), e.getMessage());

        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:bass_guitar", "\"C1/1\""), "bad.json"));
        assertTrue(e.getMessage().contains("outside the range"), e.getMessage());

        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse(minimal("xercamusic:piano", "\"H4/1\""), "bad.json"));
        assertTrue(e.getMessage().contains("token \"H4/1\""), e.getMessage());

        e = assertThrows(PresetFormatException.class, () -> PresetScores.parse("{\"title\": \"t\", \"bpm\": 100,", "bad.json"));
        assertEquals("bad.json", e.source());

        e = assertThrows(PresetFormatException.class, () -> PresetScores.parse("{\"title\": \"t\"}", "bad.json"));
        assertTrue(e.getMessage().contains("missing field"), e.getMessage());

        e = assertThrows(PresetFormatException.class,
                () -> PresetScores.parse("{\"title\": \"t\", \"bpm\": 100, \"tempo\": 3, \"parts\": []}", "bad.json"));
        assertTrue(e.getMessage().contains("unknown field \"tempo\""), e.getMessage());
    }

    @Test
    void getRejectsBadIdsAndMissingResources() {
        assertThrows(IllegalArgumentException.class, () -> PresetScores.get("../x"));
        assertThrows(IllegalArgumentException.class, () -> PresetScores.get("no_such_preset"));
    }

    // ---------------------------------------------------------------- 工具

    private static void assertMelody(Score s, int[][] expected, int part) {
        // 只比音符：结尾留的空小节是一个显式休止（决策 #39）
        List<Event> evs = s.parts().get(part).voices().get(0).events().stream().filter(e -> e instanceof ChordEvent).toList();
        assertEquals(expected.length, evs.size());
        int tick = 0;
        for (int i = 0; i < expected.length; i++) {
            ChordEvent c = (ChordEvent) evs.get(i);
            assertEquals(1, c.pitches().size());
            assertEquals(expected[i][0], c.pitches().get(0).midi(), "note " + i + " pitch");
            assertEquals(tick, c.tick(), "note " + i + " tick");
            assertEquals(expected[i][1] * EIGHTH, c.duration(), "note " + i + " duration");
            tick += c.duration();
        }
    }

    private static int lastEnd(Part p) {
        int end = 0;
        for (Voice v : p.voices()) end = Math.max(end, v.endTick());
        return end;
    }

    private static List<Integer> pitches(Part p) {
        List<Integer> out = new ArrayList<>();
        for (Event e : p.voices().get(0).events()) {
            if (e instanceof ChordEvent c) c.pitches().forEach(n -> out.add(n.midi()));
        }
        return out;
    }
}
