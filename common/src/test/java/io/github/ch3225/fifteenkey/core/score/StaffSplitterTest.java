package io.github.ch3225.fifteenkey.core.score;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分层（决策 #52）：主旋律一层、低音区的和声一层；不按音高逐个音切，只有一层的不分。
 * 用随 mod 发的预置曲当材料：它们的声部本来就是按角色分开写的，并到一起再分，看分不分得回去。
 */
class StaffSplitterTest {
    private static final int Q = Score.PPQ;

    private static StaffSplitter.Note n(int beat, int beats, int midi) {
        return new StaffSplitter.Note(beat * Q / 2, (beat + beats) * Q / 2, midi); // 单位：八分音符
    }

    private static List<StaffSplitter.Note> list(StaffSplitter.Note... notes) {
        return new ArrayList<>(List.of(notes));
    }

    /** 一个声部里发声的音，延音线连着的算一个。 */
    private static List<StaffSplitter.Note> notes(Part p) {
        List<StaffSplitter.Note> out = new ArrayList<>();
        for (Voice v : p.voices()) {
            Map<Integer, Integer> open = new HashMap<>();
            for (Event e : v.events()) {
                Map<Integer, Integer> next = new HashMap<>();
                if (e instanceof ChordEvent c) {
                    for (NotePitch x : c.pitches()) {
                        int start = open.getOrDefault(x.midi(), c.tick());
                        if (x.tieNext()) {
                            next.put(x.midi(), start);
                        } else {
                            out.add(new StaffSplitter.Note(start, c.endTick(), x.midi()));
                        }
                    }
                }
                open = next;
            }
        }
        return out;
    }

    private static int count(boolean[] flags, int from, int to, boolean value) {
        int n = 0;
        for (int i = from; i < to; i++) {
            n += flags[i] == value ? 1 : 0;
        }
        return n;
    }

    // =========================================================== 只有一层的不分

    /**
     * 原作在一行谱上真的写了两个声部的地方：夜后咏叹调的第一小提琴有几小节上面拉长音、下面另走一条线
     * （原谱第 10–11、20、22、50、82–84 小节），分出 23 / 736 个音是对的，不算误分。
     */
    private static final java.util.Set<String> TWO_VOICES_ON_ONE_STAFF = java.util.Set.of("der_hoelle_rache / Violin I");

    @Test
    void noSingleStaffPartOfAnyPresetIsSplit() {
        int parts = 0;
        for (String id : PresetIds.all()) {
            for (Part p : PresetScores.get(id).parts()) {
                if (p.staffType() == StaffType.GRAND) {
                    continue;
                }
                if (TWO_VOICES_ON_ONE_STAFF.contains(id + " / " + p.name())) {
                    continue;
                }
                parts++;
                assertNull(StaffSplitter.lowerLayer(notes(p)), id + " / " + p.name() + " 是一个角色，不该分成两层");
            }
        }
        assertTrue(parts >= 55, "预置曲的单行声部都看过了：" + parts);
    }

    @Test
    void aLineOnItsOwnIsOneLayer() {
        // 一条旋律，再低、跳得再远也是一条
        assertNull(StaffSplitter.lowerLayer(list(n(0, 2, 72), n(2, 2, 55), n(4, 2, 48), n(6, 2, 84), n(8, 2, 36), n(10, 2, 79))));
        // 跨三个八度的分解和弦
        assertNull(StaffSplitter.lowerLayer(list(n(0, 1, 36), n(1, 1, 43), n(2, 1, 52), n(3, 1, 60), n(4, 1, 64), n(5, 1, 72), n(6, 1, 76), n(7, 1, 84))));
        assertNull(StaffSplitter.lowerLayer(list()));
        assertNull(StaffSplitter.lowerLayer(list(n(0, 2, 60))));
    }

    @Test
    void parallelThirdsAndSixthsAreOneLayer() {
        List<StaffSplitter.Note> sixths = new ArrayList<>();
        List<StaffSplitter.Note> thirds = new ArrayList<>();
        int[] tune = {72, 74, 76, 77, 79, 77, 76, 74, 72};
        for (int i = 0; i < tune.length; i++) {
            sixths.add(n(i * 2, 2, tune[i]));
            sixths.add(n(i * 2, 2, tune[i] - 9));
            thirds.add(n(i * 2, 2, tune[i] - 12));
            thirds.add(n(i * 2, 2, tune[i] - 16));
        }
        assertNull(StaffSplitter.lowerLayer(sixths));
        assertNull(StaffSplitter.lowerLayer(thirds));
    }

    @Test
    void anOctaveDoubledLineIsOneLayer() {
        // 一只手弹的八度（A3 + A4 这一带，正好跨着中央 C）：一起按下、一起松开，是一个角色
        List<StaffSplitter.Note> octaves = new ArrayList<>();
        int[] tune = {57, 59, 60, 62, 64, 62, 60, 59, 57};
        for (int i = 0; i < tune.length; i++) {
            octaves.add(n(i * 2, 2, tune[i]));
            octaves.add(n(i * 2, 2, tune[i] + 12));
        }
        assertNull(StaffSplitter.lowerLayer(octaves));
    }

    @Test
    void twoLowLinesAreOneLayer() {
        // 大提琴和低音提琴：两条都在低音区，是一条低音线加了厚度，不是“旋律 + 低音”
        List<StaffSplitter.Note> low = new ArrayList<>();
        int[] cello = {48, 50, 52, 53, 55, 53, 52, 50};
        for (int i = 0; i < cello.length; i++) {
            low.add(n(i * 2, 2, cello[i]));
            low.add(n(i * 4 / 2 * 2, 4, 36 - (i % 2)));
        }
        assertNull(StaffSplitter.lowerLayer(low));
    }

    @Test
    void aLegatoLineIsOneLayer() {
        // 一条旋律，中间跳到低处走三个音再回来。第三个音拖长了一格，盖住了下面那个音的开头（连奏）：还是一条线
        assertNull(StaffSplitter.lowerLayer(list(n(0, 2, 72), n(2, 2, 74), n(4, 3, 76), n(6, 2, 55), n(8, 2, 57), n(10, 2, 59),
                n(12, 2, 72), n(14, 2, 74))));
        // 每个音都比间隔长一格、长三格（盖住后面一个、两个音）也一样
        for (int longer : new int[]{1, 3}) {
            List<StaffSplitter.Note> line = new ArrayList<>();
            int[] tune = {72, 74, 76, 55, 57, 59, 72, 74, 40, 43, 84, 79};
            for (int i = 0; i < tune.length; i++) {
                line.add(n(i * 2, 2 + longer, tune[i]));
            }
            assertNull(StaffSplitter.lowerLayer(line), "each note " + longer + " longer than the step");
        }
    }

    @Test
    void anArpeggioLeftRingingIsOneLayer() {
        // 分解和弦 F2 C3 A3 C4 F4 A4 C5 F5，每个音都留着不松开，一直响到最后：是一个和弦慢慢铺开，不是“低音 + 旋律”
        int[] chord = {41, 48, 57, 60, 65, 69, 72, 77};
        List<StaffSplitter.Note> ringing = new ArrayList<>();
        List<StaffSplitter.Note> fixedLength = new ArrayList<>();
        for (int i = 0; i < chord.length; i++) {
            ringing.add(n(i, chord.length + 4 - i, chord[i]));
            fixedLength.add(n(i, 6, chord[i])); // 每个音响六格，后面的音一个个叠上来
        }
        assertNull(StaffSplitter.lowerLayer(ringing));
        assertNull(StaffSplitter.lowerLayer(fixedLength));
        // 最后一个音一起音大家就一起收（没有多响的那几格）也一样
        List<StaffSplitter.Note> cutShort = new ArrayList<>();
        for (int i = 0; i < chord.length; i++) {
            cutShort.add(n(i, chord.length - i, chord[i]));
        }
        assertNull(StaffSplitter.lowerLayer(cutShort));
    }

    @Test
    void octavesWithOneNoteHeldLongerAreOneLayer() {
        // 一只手的八度，上面的音比下面的晚松开一点
        List<StaffSplitter.Note> octaves = new ArrayList<>();
        int[] tune = {57, 59, 60, 62, 64, 62, 60};
        for (int i = 0; i < tune.length; i++) {
            octaves.add(n(i * 2, 2, tune[i]));
            octaves.add(n(i * 2, 3, tune[i] + 12));
        }
        assertNull(StaffSplitter.lowerLayer(octaves));
        // 上面的音用延音线拖过去、下面的音重新按一次（旋律线里的写法）：也是一只手
        ChordEvent first = new ChordEvent(0, Q, List.of(NotePitch.of(57), NotePitch.of(69).withTie(true)), 90, null, null);
        Voice hand = new Voice(0, List.of(first, ChordEvent.of(Q, Q, 90, 57, 69), ChordEvent.of(2 * Q, Q, 90, 59, 71)));
        assertNull(StaffSplitter.layers(List.of(hand)));
    }

    // =========================================================== 两层的分开

    @Test
    void aMelodyOverABassIsTwoLayers() {
        // 旋律四分音符，低音二分音符；旋律最低到 G3，低音最高到 C3
        List<StaffSplitter.Note> all = list(
                n(0, 2, 72), n(2, 2, 67), n(4, 2, 64), n(6, 2, 60), n(8, 2, 55), n(10, 2, 60), n(12, 2, 64), n(14, 2, 72),
                n(0, 4, 36), n(4, 4, 43), n(8, 4, 48), n(12, 4, 43));
        boolean[] lower = StaffSplitter.lowerLayer(all);
        assertNotNull(lower);
        assertEquals(0, count(lower, 0, 8, true), "旋律全在上面一层，包括 G3");
        assertEquals(4, count(lower, 8, 12, true), "低音全在下面一层");
    }

    @Test
    void aHeldNoteAgainstAMovingLineIsTwoLayers() {
        // 低音 C2 按住，旋律晚半拍进来、在上面走（没有哪两个音是一起按下的）
        List<StaffSplitter.Note> overBass = list(n(0, 8, 36), n(1, 2, 72), n(3, 2, 74), n(5, 2, 76),
                n(8, 8, 43), n(9, 2, 79), n(11, 2, 77), n(13, 2, 74));
        boolean[] lower = StaffSplitter.lowerLayer(overBass);
        assertNotNull(lower);
        for (int i = 0; i < overBass.size(); i++) {
            assertEquals(overBass.get(i).midi() < 60, lower[i], "note " + overBass.get(i).midi());
        }
        // 反过来：上面的长音按住，低音在下面走
        List<StaffSplitter.Note> underMelody = list(n(0, 8, 79), n(1, 2, 43), n(3, 2, 45), n(5, 2, 47),
                n(8, 8, 76), n(9, 2, 48), n(11, 2, 43), n(13, 2, 36));
        lower = StaffSplitter.lowerLayer(underMelody);
        assertNotNull(lower);
        for (int i = 0; i < underMelody.size(); i++) {
            assertEquals(underMelody.get(i).midi() < 60, lower[i], "note " + underMelody.get(i).midi());
        }
        // 长音底下只进来一个音：不够，算一层
        assertNull(StaffSplitter.lowerLayer(list(n(0, 8, 79), n(2, 2, 43), n(8, 4, 77), n(12, 4, 76))));
        // 上面那条线连奏、每个音盖住下一个音一点点（二分音符多出一个十六分音符）：还是“接连走”
        int more = Q / 4;
        List<StaffSplitter.Note> legato = list(new StaffSplitter.Note(0, 8 * Q, 36),
                new StaffSplitter.Note(Q / 2, Q / 2 + 2 * Q + more, 72), new StaffSplitter.Note(Q / 2 + 2 * Q, Q / 2 + 4 * Q + more, 74),
                new StaffSplitter.Note(Q / 2 + 4 * Q, Q / 2 + 6 * Q, 76));
        lower = StaffSplitter.lowerLayer(legato);
        assertNotNull(lower);
        assertEquals(1, count(lower, 0, lower.length, true));
        assertTrue(lower[0]);
    }

    /**
     * 主旋律不写在高音谱表上的曲子，谈不上“旋律在上、低音在下”：大提琴组曲前奏曲和《快乐的农夫》的旋律本身在低音区
     * （低音谱表），雨滴前奏曲中段的旋律在下面一行（两行）。新加这样的曲子要先确认过再加进名单。
     */
    private static final java.util.Set<String> MELODY_NOT_ON_A_TREBLE_STAFF =
            java.util.Set.of("cello_suite_1_prelude", "froehlicher_landmann", "raindrop_prelude");
    /**
     * 低音声部里带着原作写在中音区的一条线的曲子：悲怆第二乐章第 9–11、14–16、59–61 小节，
     * 大提琴拉的是贝多芬单独写的那条低音线（高到中央 C），分层时有 7 / 139 个音归到上面一层，不算误分。
     */
    private static final java.util.Set<String> BASS_LINE_REACHES_THE_MIDDLE = java.util.Set.of("pathetique_adagio");

    @Test
    void theMelodyOfEveryPresetSeparatesFromItsBass() {
        int checked = 0;
        for (String id : PresetIds.all()) {
            Score s = PresetScores.get(id);
            if (s.parts().get(0).staffType() != StaffType.SINGLE_TREBLE) {
                assertTrue(MELODY_NOT_ON_A_TREBLE_STAFF.contains(id), id + "：主旋律不在高音谱表上，确认过再加进名单");
                continue;
            }
            assertFalse(MELODY_NOT_ON_A_TREBLE_STAFF.contains(id), id + "：主旋律在高音谱表上，不该在名单里");
            if (BASS_LINE_REACHES_THE_MIDDLE.contains(id)) {
                continue;
            }
            checked++;
            List<StaffSplitter.Note> melody = notes(s.parts().get(0));
            List<StaffSplitter.Note> bass = notes(s.parts().get(s.parts().size() - 1));
            List<StaffSplitter.Note> all = new ArrayList<>(melody);
            all.addAll(bass);
            boolean[] lower = StaffSplitter.lowerLayer(all);
            assertNotNull(lower, id + "：旋律 + 低音应该是两层");
            int melodyDown = count(lower, 0, melody.size(), true);
            int bassUp = count(lower, melody.size(), all.size(), false);
            assertTrue(melodyDown * 100 <= melody.size(), id + "：旋律的音被放到下面一层 " + melodyDown + " / " + melody.size());
            assertEquals(0, bassUp, id + "：低音的音被放到上面一层");
        }
        assertEquals(PresetIds.all().size() - MELODY_NOT_ON_A_TREBLE_STAFF.size() - BASS_LINE_REACHES_THE_MIDDLE.size(), checked,
                "除了两份名单里的，每首预置曲都看过了");
    }

    @Test
    void theTwoHandsOfTheTurkishMarchSeparate() {
        // 右手常弹八度叠音，左手有时升到中央 C 以上：一张钢琴谱写在一行里的样子
        Score s = PresetScores.get("turkish_march");
        List<StaffSplitter.Note> right = notes(s.parts().get(0));
        List<StaffSplitter.Note> left = notes(s.parts().get(1));
        List<StaffSplitter.Note> all = new ArrayList<>(right);
        all.addAll(left);
        boolean[] lower = StaffSplitter.lowerLayer(all);
        assertNotNull(lower);
        int rightDown = count(lower, 0, right.size(), true);
        int leftUp = count(lower, right.size(), all.size(), false);
        assertTrue(rightDown * 100 <= right.size(), "右手的音被放到下面一层 " + rightDown + " / " + right.size());
        assertTrue(leftUp * 100 <= left.size(), "左手的音被放到上面一层 " + leftUp + " / " + left.size());
    }

    @Test
    void bassNotesTakingTurnsWithChordsAreTwoLayers() {
        // “嘭—嚓”：低音单音和上面的和弦轮流出现，从不同时响
        List<StaffSplitter.Note> all = new ArrayList<>();
        int[] bass = {43, 38, 43, 38, 36, 43, 36, 43};
        for (int i = 0; i < bass.length; i++) {
            all.add(n(i * 2, 1, bass[i]));
            for (int m : new int[]{55, 59, 62}) {
                all.add(n(i * 2 + 1, 1, m));
            }
        }
        boolean[] lower = StaffSplitter.lowerLayer(all);
        assertNotNull(lower);
        for (int i = 0; i < all.size(); i++) {
            assertEquals(all.get(i).midi() < 50, lower[i], "第 " + i + " 个音 " + all.get(i).midi());
        }
        // 同样的写法整个都在低音区（左手的“嘭—嚓”）：上面那层也很低，留在一行
        List<StaffSplitter.Note> lowAll = new ArrayList<>();
        for (StaffSplitter.Note x : all) {
            lowAll.add(new StaffSplitter.Note(x.tick(), x.end(), x.midi() - 12));
        }
        assertNull(StaffSplitter.lowerLayer(lowAll));
    }

    @Test
    void theHandWrittenStavesOfJingleBellsAreFoundAgain() {
        // 铃儿响叮当的 Accompaniment 是手工按角色写成两行的（低音单音在下、和弦在上）：并成一行再分，结果一样
        Part p = PresetScores.get("jingle_bells").parts().stream().filter(x -> x.staffType() == StaffType.GRAND).findFirst().orElseThrow();
        List<StaffSplitter.Note> all = new ArrayList<>();
        List<Boolean> written = new ArrayList<>();
        for (Voice v : p.voices()) {
            for (StaffSplitter.Note x : notes(new Part("", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, v.events()))))) {
                all.add(x);
                written.add(v.staff() == 1);
            }
        }
        boolean[] lower = StaffSplitter.lowerLayer(all);
        assertNotNull(lower);
        boolean[] expected = new boolean[written.size()];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = written.get(i);
        }
        assertArrayEquals(expected, lower);
    }

    @Test
    void aSingleBassNoteUnderTheLastMelodyNoteGoesDown() {
        List<StaffSplitter.Note> all = list(n(0, 2, 72), n(2, 2, 74), n(4, 2, 76), n(6, 2, 74), n(8, 8, 72), n(8, 8, 36));
        boolean[] lower = StaffSplitter.lowerLayer(all);
        assertNotNull(lower);
        assertEquals(1, count(lower, 0, all.size(), true));
        assertTrue(lower[5]);
    }

    // =========================================================== 什么输入都不出错

    @Test
    void anyNotesGiveAnAnswerWithoutFailing() {
        // 随手乱写的音（重叠、同音高叠着、长短不一、极高极低）：要么不分，要么每个音都有去处；
        // 分了的话两层都有音，下面一层的中位音高比上面一层的低
        java.util.Random random = new java.util.Random(20261227L);
        int split = 0;
        for (int round = 0; round < 400; round++) {
            List<StaffSplitter.Note> all = new ArrayList<>();
            int count = random.nextInt(60);
            int center = 30 + random.nextInt(70);
            int spread = 1 + random.nextInt(50);
            for (int i = 0; i < count; i++) {
                int tick = random.nextInt(40) * 120;
                int length = (1 + random.nextInt(16)) * 120;
                int midi = Math.max(0, Math.min(127, center + random.nextInt(2 * spread + 1) - spread));
                all.add(new StaffSplitter.Note(tick, tick + length, midi));
            }
            boolean[] lower = StaffSplitter.lowerLayer(all);
            if (lower == null) {
                continue;
            }
            assertEquals(all.size(), lower.length);
            List<Integer> up = new ArrayList<>();
            List<Integer> down = new ArrayList<>();
            for (int i = 0; i < lower.length; i++) {
                (lower[i] ? down : up).add(all.get(i).midi());
            }
            assertTrue(!up.isEmpty() && !down.isEmpty(), "round " + round + ": both layers hold notes");
            java.util.Collections.sort(up);
            java.util.Collections.sort(down);
            assertTrue(down.get(down.size() / 2) < up.get((up.size() - 1) / 2), "round " + round + ": the lower layer sits lower");
            split++;
        }
        assertTrue(split > 20, "some of the random note sets do have two layers: " + split);
        // 音高不在 0..127 里的：不分，也不出错
        assertNull(StaffSplitter.lowerLayer(list(new StaffSplitter.Note(0, 480, 200), new StaffSplitter.Note(0, 480, 20))));
        assertNull(StaffSplitter.lowerLayer(list(new StaffSplitter.Note(0, 480, -3), new StaffSplitter.Note(0, 480, 90))));
    }

    // =========================================================== 一个声部的几条旋律线

    @Test
    void tiedNotesStayInOneLayer() {
        // 低音 C2 用延音线连了两小节，旋律在上面走
        ChordEvent first = new ChordEvent(0, 4 * Q, List.of(NotePitch.of(36).withTie(true)), 90, null, null);
        ChordEvent second = ChordEvent.of(4 * Q, 4 * Q, 90, 36);
        Voice bass = new Voice(0, List.of(first, second));
        List<Event> tune = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tune.add(ChordEvent.of(i * Q, Q, 90, 72 + (i % 3) * 2));
        }
        StaffSplitter.Layers layers = StaffSplitter.layers(List.of(new Voice(0, tune), bass));
        assertNotNull(layers);
        assertTrue(layers.isLower(1, 0, 36));
        assertTrue(layers.isLower(1, 1, 36));
        for (int i = 0; i < 8; i++) {
            assertFalse(layers.isLower(0, i, 72 + (i % 3) * 2));
        }
        // 只有旋律：一层
        assertNull(StaffSplitter.layers(List.of(new Voice(0, tune))));

        // 中央 C 用延音线连了两小节；另一条线前一小节在它上面很远，后一小节到了它下面很远。
        // 分界线会从它上面移到它下面，但连着的两段是一个音，只能在同一层
        Voice held = new Voice(0, List.of(new ChordEvent(0, 4 * Q, List.of(NotePitch.of(60).withTie(true)), 90, null, null),
                ChordEvent.of(4 * Q, 4 * Q, 90, 60)));
        List<Event> moving = new ArrayList<>();
        int[] line = {84, 86, 88, 86, 36, 38, 40, 38};
        for (int i = 0; i < line.length; i++) {
            moving.add(ChordEvent.of(i * Q, Q, 90, line[i]));
        }
        StaffSplitter.Layers crossing = StaffSplitter.layers(List.of(held, new Voice(0, moving)));
        assertNotNull(crossing);
        assertEquals(crossing.isLower(0, 0, 60), crossing.isLower(0, 1, 60), "both tied halves on one staff");
        for (int i = 0; i < line.length; i++) {
            assertEquals(line[i] < 60, crossing.isLower(1, i, line[i]), "moving note " + line[i]);
        }
    }
}
