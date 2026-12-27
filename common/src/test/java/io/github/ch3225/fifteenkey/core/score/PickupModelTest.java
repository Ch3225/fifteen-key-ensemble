package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** 弱起小节（pickupTicks）：拍号表的 tick ↔ 小节换算、编解码（含旧数据）、预置乐谱。 */
class PickupModelTest {
    private static final int Q = Score.PPQ;
    private static final int BAR = 4 * Q;

    private static TimeSigMap p44(int pickup) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4)), pickup);
    }

    @Test
    void tickMeasureHelpersWithOneBeatPickup() {
        TimeSigMap ts = p44(Q);
        assertEquals(Q, ts.pickupTicks());
        assertTrue(ts.hasPickup());
        // 小节序号：弱起 = 0，第一个整小节 = 1
        assertEquals(0, ts.measureStartTick(0));
        assertEquals(Q, ts.measureStartTick(1));
        assertEquals(Q + BAR, ts.measureStartTick(2));
        assertEquals(0, ts.measureAt(0));
        assertEquals(0, ts.measureAt(Q - 1));
        assertEquals(1, ts.measureAt(Q));
        assertEquals(1, ts.measureAt(Q + BAR - 1));
        assertEquals(2, ts.measureAt(Q + BAR));
        assertEquals(Q, ts.barTicks(0));
        assertEquals(BAR, ts.barTicks(1));
        // 拍子强弱：弱起靠右对齐，最后一拍 = 整小节的第 4 拍
        assertEquals(Q - BAR, ts.metricStartTick(0));
        assertEquals(Q, ts.metricStartTick(1));
        assertEquals(4, ts.changeAtMeasure(0).num());
        assertEquals(4, ts.changeAtMeasure(1).num());
        // 往回外推
        assertEquals(-BAR, ts.measureStartTick(-1));
        assertEquals(-1, ts.measureAt(-1));
        // 一致性：每个小节的起点属于它自己，终点属于下一个
        for (int bar = 0; bar < 6; bar++) {
            int s = ts.measureStartTick(bar);
            assertEquals(bar, ts.measureAt(s));
            assertEquals(bar, ts.measureAt(s + ts.barTicks(bar) - 1));
            assertEquals(bar + 1, ts.measureAt(s + ts.barTicks(bar)));
        }
    }

    @Test
    void timeSignatureChangesCountWholeMeasuresOnly() {
        // 整小节 0、1 是 4/4，从整小节 2 起 3/4；弱起 1 拍
        TimeSigMap ts = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(2, 3, 4)), Q);
        assertEquals(2, ts.changes().size());
        assertEquals(Q + 2 * BAR, ts.measureStartTick(3)); // 小节序号 3 = 整小节 2
        assertEquals(3, ts.measureAt(Q + 2 * BAR));
        assertEquals(3 * Q, ts.barTicks(3));
        assertEquals(3, ts.changeAtMeasure(3).num());
        assertEquals(4, ts.changeAtMeasure(2).num());
        assertEquals(4, ts.changeAtTick(Q + 2 * BAR - 1).num());
        assertEquals(3, ts.changeAtTick(Q + 2 * BAR).num());
        assertEquals(Q + 2 * BAR + 3 * Q, ts.measureStartTick(4));
    }

    @Test
    void noPickupIsUnchanged() {
        TimeSigMap ts = TimeSigMap.COMMON;
        assertEquals(0, ts.pickupTicks());
        assertFalse(ts.hasPickup());
        assertEquals(0, ts.measureStartTick(0));
        assertEquals(BAR, ts.measureStartTick(1));
        assertEquals(1, ts.measureAt(BAR));
        assertEquals(BAR, ts.barTicks(0));
        assertEquals(0, ts.metricStartTick(0));
        assertEquals(ts, TimeSigMap.COMMON.withPickup(0));
        assertNotEquals(ts, p44(Q));
        assertNotEquals(ts.hashCode(), p44(Q).hashCode());
    }

    @Test
    void invalidPickupIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> p44(-1));
        assertThrows(IllegalArgumentException.class, () -> p44(BAR));
        assertThrows(IllegalArgumentException.class, () -> TimeSigMap.COMMON.withPickup(BAR + 1));
        assertDoesNotThrow(() -> p44(BAR - 1));
        // 弱起长度按第一个拍号算：3/4 的整小节是 1440
        assertThrows(IllegalArgumentException.class,
                () -> new TimeSigMap(List.of(new TimeSigMap.Change(0, 3, 4)), 3 * Q));
    }

    private static Score scoreWith(TimeSigMap ts) {
        Part p = new Part("p", 3, StaffType.SINGLE_TREBLE,
                List.of(new Voice(0, List.of(ChordEvent.of(0, Q, 90, 64), ChordEvent.of(Q, BAR, 90, 60)))));
        return new Score(new ScoreMeta("t", "a", 2), TempoMap.constant(9000), ts, KeySigMap.C_MAJOR, List.of(p));
    }

    @Test
    void codecRoundTripKeepsPickup() {
        Score s = scoreWith(p44(Q));
        assertEquals(Q, s.pickupTicks());
        assertEquals(List.of(), s.validate());
        Map<String, Object> tree = ScoreCodec.encode(s);
        assertEquals(ScoreCodec.FORMAT, tree.get("fmt"));
        assertEquals(Q, tree.get("pickup"));
        Score back = ScoreCodec.decode(tree);
        assertEquals(s, back);
        assertEquals(Q, back.pickupTicks());
    }

    @Test
    void noPickupDoesNotWriteTheField() {
        Map<String, Object> tree = ScoreCodec.encode(scoreWith(TimeSigMap.COMMON));
        assertFalse(tree.containsKey("pickup"));
        assertEquals(0, ScoreCodec.decode(tree).pickupTicks());
    }

    @Test
    void oldFormatOneDataStillReads() {
        // 旧存档：fmt = 1，没有 pickup 字段
        Map<String, Object> tree = new LinkedHashMap<>(ScoreCodec.encode(scoreWith(TimeSigMap.COMMON)));
        tree.put("fmt", 1);
        Score old = ScoreCodec.decode(tree);
        assertEquals(0, old.pickupTicks());
        assertEquals(scoreWith(TimeSigMap.COMMON), old);
        // 太旧 / 太新的格式仍拒绝
        tree.put("fmt", 0);
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(tree));
        tree.put("fmt", ScoreCodec.FORMAT + 1);
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(tree));
    }

    @Test
    void randomScoresWithPickupRoundTrip() {
        Random r = new Random(7);
        for (int i = 0; i < 200; i++) {
            Score s = ScoreCodecTest.randomScore(r);
            int mt = s.timeSigs().changes().get(0).measureTicks();
            int pick = mt > 1 && r.nextBoolean() ? 1 + r.nextInt(mt - 1) : 0;
            Score withPickup = new Score(s.meta(), s.tempo(), s.timeSigs().withPickup(pick), s.keySigs(), s.parts());
            Score back = ScoreCodec.decode(ScoreCodec.encode(withPickup));
            assertEquals(withPickup, back, "seed round " + i);
            assertEquals(pick, back.pickupTicks());
        }
    }

    @Test
    void presetAuldLangSyneUsesPickupNotAFakeMeter() {
        Score s = PresetScores.get("auld_lang_syne");
        assertEquals(Q, s.pickupTicks());
        assertEquals(List.of(new TimeSigMap.Change(0, 4, 4)), s.timeSigs().changes());
        // 其他预置没有弱起
        assertEquals(0, PresetScores.get("twinkle").pickupTicks());
    }

    @Test
    void presetPickupMustBeShorterThanOneBar() {
        String json = "{\"title\":\"x\",\"bpm\":100,\"time\":\"3/4\",\"pickup\":\"3/4\","
                + "\"parts\":[{\"instrument\":\"xercamusic:piano\",\"bars\":[\"C4/2.\"]}]}";
        PresetFormatException e = assertThrows(PresetFormatException.class, () -> PresetScores.parse(json, "bad.json"));
        assertTrue(e.getMessage().contains("pickup"), e.getMessage());
        String ok = json.replace("\"3/4\",\"parts\"", "\"1/4\",\"parts\"").replace("C4/2.", "C4/4\",\"C4/2.");
        assertEquals(Q, PresetScores.parse(ok, "ok.json").pickupTicks());
    }
}
