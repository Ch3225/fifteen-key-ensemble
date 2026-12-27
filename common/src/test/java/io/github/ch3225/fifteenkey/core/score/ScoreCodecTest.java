package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ScoreCodecTest {
    private static final int[] DENS = {1, 2, 4, 8, 16, 32, 64};

    // ---------- 随机乐谱 ----------

    static Score randomScore(Random r) {
        TempoMap.Builder tb = TempoMap.builder().point(0, 3000 + r.nextInt(20000));
        int t = 0;
        for (int i = r.nextInt(5); i > 0; i--) {
            t += 1 + r.nextInt(5000);
            if (r.nextBoolean()) {
                int len = 1 + r.nextInt(3000);
                tb.ramp(t, t + len, 3000 + r.nextInt(20000), 3000 + r.nextInt(20000));
                t += len;
            } else {
                tb.point(t, 3000 + r.nextInt(20000));
            }
        }
        List<TimeSigMap.Change> ts = new ArrayList<>();
        ts.add(new TimeSigMap.Change(0, 1 + r.nextInt(12), DENS[r.nextInt(DENS.length)]));
        int m = 0;
        for (int i = r.nextInt(3); i > 0; i--) {
            m += 1 + r.nextInt(20);
            ts.add(new TimeSigMap.Change(m, 1 + r.nextInt(12), DENS[r.nextInt(DENS.length)]));
        }
        List<KeySigMap.Change> ks = new ArrayList<>();
        int kt = r.nextInt(100);
        for (int i = r.nextInt(3); i > 0; i--) {
            ks.add(new KeySigMap.Change(kt, r.nextInt(15) - 7));
            kt += 1 + r.nextInt(5000);
        }
        List<Part> parts = new ArrayList<>();
        for (int p = r.nextInt(4); p > 0; p--) parts.add(randomPart(r));
        String title = r.nextBoolean() ? "测试曲 #" + r.nextInt(100) : "";
        return new Score(new ScoreMeta(title, "作者\u0000x", r.nextInt(1000)), tb.build(), new TimeSigMap(ts),
                new KeySigMap(ks), parts);
    }

    static Part randomPart(Random r) {
        StaffType st = StaffType.values()[r.nextInt(3)];
        List<Voice> voices = new ArrayList<>();
        for (int v = r.nextInt(6); v > 0; v--) voices.add(randomVoice(r, r.nextInt(st.staffCount())));
        List<DynamicMark> dyn = new ArrayList<>();
        for (int i = r.nextInt(4); i > 0; i--) dyn.add(new DynamicMark(r.nextInt(10000), Dynamic.values()[r.nextInt(8)]));
        List<Hairpin> hp = new ArrayList<>();
        for (int i = r.nextInt(3); i > 0; i--) hp.add(new Hairpin(r.nextInt(5000), r.nextInt(10000), r.nextBoolean()));
        return new Part("声部" + r.nextInt(10), r.nextInt(20), st, voices, dyn, hp);
    }

    static Voice randomVoice(Random r, int staff) {
        List<Event> ev = new ArrayList<>();
        int tick = r.nextInt(500);
        for (int i = r.nextInt(60); i > 0; i--) {
            int dur = 1 + r.nextInt(960);
            Tuplet tu = r.nextInt(7) == 0 ? new Tuplet(1 + r.nextInt(9), 1 + r.nextInt(9), r.nextInt(100)) : null;
            NotatedValue nv = r.nextInt(5) == 0 ? new NotatedValue(r.nextInt(7), r.nextInt(4)) : null;
            if (r.nextInt(5) == 0) {
                ev.add(new RestEvent(tick, dur, tu, nv));
            } else {
                List<NotePitch> ps = new ArrayList<>();
                for (int k = 1 + r.nextInt(4); k > 0; k--) {
                    Spelling sp = r.nextInt(3) == 0 ? new Spelling(r.nextInt(7), r.nextInt(5) - 2) : null;
                    Glissando gl = r.nextInt(10) == 0
                            ? new Glissando(r.nextInt(128), Glissando.Type.values()[r.nextInt(2)]) : null;
                    ps.add(new NotePitch(r.nextInt(128), sp, r.nextInt(5) == 0, gl));
                }
                ev.add(new ChordEvent(tick, dur, ps, r.nextInt(128), tu, nv));
            }
            // 偶尔倒退：编解码不依赖事件有序
            tick += r.nextInt(10) == 0 ? -r.nextInt(100) : r.nextInt(1000);
        }
        return new Voice(staff, ev);
    }

    static Score single(Event... events) {
        return new Score(new ScoreMeta("t", "a", 1), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of(events))))));
    }

    /** 树中只能出现可直接映射到 NBT 的类型；List 只放 Map。 */
    static void assertNbtLike(Object v) {
        if (v instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                assertInstanceOf(String.class, e.getKey());
                assertNbtLike(e.getValue());
            }
        } else if (v instanceof List<?> l) {
            for (Object o : l) {
                assertInstanceOf(Map.class, o);
                assertNbtLike(o);
            }
        } else {
            assertTrue(v instanceof Integer || v instanceof Long || v instanceof String || v instanceof byte[]
                    || v instanceof int[], () -> "unexpected " + (v == null ? "null" : v.getClass()));
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> voiceOf(Map<String, Object> tree) {
        List<Object> parts = (List<Object>) tree.get("parts");
        Map<String, Object> part = (Map<String, Object>) parts.get(0);
        return (Map<String, Object>) ((List<Object>) part.get("voices")).get(0);
    }

    // ---------- 测试 ----------

    @Test
    void randomScoresRoundTripExactly() {
        for (int seed = 0; seed < 300; seed++) {
            Score s = randomScore(new Random(seed));
            Map<String, Object> tree = ScoreCodec.encode(s);
            assertNbtLike(tree);
            Score back = ScoreCodec.decode(tree);
            assertEquals(s, back, "seed " + seed);
            assertEquals(ScoreCodec.estimateBytes(s), ScoreCodec.estimateBytes(back));
        }
    }

    @Test
    void convertedScoreRoundTrips() {
        Score s = LegacyConverter.convert(List.of(LegacyConverterTest.sheet(8, new int[]{36, 0, 4},
                new int[]{72, 0, 4}, new int[]{52, 4, 4}, new int[]{64, 4, 4}))).score();
        assertEquals(s, ScoreCodec.decode(ScoreCodec.encode(s)));
    }

    @Test
    void emptyScoreOmitsOptionalTables() {
        Score s = new Score(new ScoreMeta("", "", 0), TempoMap.constant(12000), TimeSigMap.COMMON, KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.GRAND, List.of(new Voice(1, List.of())))));
        Map<String, Object> tree = ScoreCodec.encode(s);
        assertEquals(s, ScoreCodec.decode(tree));
        assertFalse(tree.containsKey("ramps"));
        assertEquals(ScoreCodec.FORMAT, tree.get("fmt"));
        Map<String, Object> voice = voiceOf(tree);
        assertEquals(List.of("staff", "dt", "dur", "pc", "pitch", "vel"), new ArrayList<>(voice.keySet()));
    }

    @Test
    void voiceIsStoredColumnwise() {
        Voice v = new Voice(0, List.of(
                new ChordEvent(480, 240, List.of(new NotePitch(60, new Spelling(0, 0), true, null), NotePitch.of(64)),
                        90, null, null),
                new ChordEvent(720, 240, List.of(new NotePitch(60, null, false,
                        new Glissando(67, Glissando.Type.CHROMATIC))), 70, new Tuplet(3, 2, 4),
                        new NotatedValue(NotatedValue.EIGHTH, 1)),
                RestEvent.of(960, 120)));
        Score s = new Score(new ScoreMeta("t", "a", 1), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, List.of(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of(v))));
        Map<String, Object> voice = voiceOf(ScoreCodec.encode(s));
        assertArrayEquals(new int[]{480, 240, 240}, (int[]) voice.get("dt"));
        assertArrayEquals(new int[]{240, 240, 120}, (int[]) voice.get("dur"));
        assertArrayEquals(new byte[]{2, 1, 0}, (byte[]) voice.get("pc"));
        assertArrayEquals(new byte[]{60, 64, 60}, (byte[]) voice.get("pitch"));
        assertArrayEquals(new byte[]{90, 70, 0}, (byte[]) voice.get("vel"));
        assertArrayEquals(new int[]{0}, (int[]) voice.get("spIdx"));
        assertArrayEquals(new byte[]{2}, (byte[]) voice.get("spVal"));
        assertArrayEquals(new int[]{0}, (int[]) voice.get("tie"));
        assertArrayEquals(new int[]{2}, (int[]) voice.get("glIdx"));
        assertArrayEquals(new byte[]{67}, (byte[]) voice.get("glTo"));
        assertArrayEquals(new byte[]{1}, (byte[]) voice.get("glType"));
        assertArrayEquals(new int[]{1, 3, 2, 4}, (int[]) voice.get("tup"));
        assertArrayEquals(new int[]{1}, (int[]) voice.get("ntIdx"));
        assertArrayEquals(new byte[]{13}, (byte[]) voice.get("ntVal"));
        assertEquals(s, ScoreCodec.decode(ScoreCodec.encode(s)));
    }

    @Test
    void twoThousandNotesStayWellUnder64K() {
        Random r = new Random(7);
        List<Event> plain = new ArrayList<>();
        List<Event> rich = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            int midi = 48 + r.nextInt(36);
            plain.add(ChordEvent.of(i * 240, 240, 64 + r.nextInt(40), midi));
            rich.add(new ChordEvent(i * 240, 240, List.of(new NotePitch(midi, Spelling.auto(midi, 0), i % 2 == 0, null)),
                    80, null, new NotatedValue(NotatedValue.EIGHTH, 0)));
        }
        int plainBytes = ScoreCodec.estimateBytes(single(plain.toArray(new Event[0])));
        int richBytes = ScoreCodec.estimateBytes(single(rich.toArray(new Event[0])));
        assertTrue(plainBytes < 24 * 1024, "plain 2000 notes = " + plainBytes + " bytes");
        assertTrue(richBytes < 48 * 1024, "fully decorated 2000 notes = " + richBytes + " bytes");
    }

    @Test
    void nbtSizeFollowsNbtLayout() {
        assertEquals(12, ScoreCodec.nbtSize(Map.of("a", 1)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("s", "ab");
        m.put("b", new byte[3]);
        assertEquals(23, ScoreCodec.nbtSize(m));
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("l", List.of(new LinkedHashMap<String, Object>()));
        assertEquals(14, ScoreCodec.nbtSize(l));
        assertEquals(13, ScoreCodec.nbtSize(Map.of("t", "中")));     // 修改版 UTF-8：3 字节
        assertEquals(12, ScoreCodec.nbtSize(Map.of("t", "\u0000"))); // \u0000 占 2 字节
        assertEquals(16, ScoreCodec.nbtSize(Map.of("n", 5L)));
        assertEquals(20, ScoreCodec.nbtSize(Map.of("a", new int[2])));
    }

    @Test
    void decodeRejectsMalformedTrees() {
        Score s = single(new ChordEvent(0, 480, List.of(new NotePitch(60, null, true, null)), 80, null, null),
                ChordEvent.of(480, 480, 80, 60));
        Map<String, Object> t1 = ScoreCodec.encode(s);
        t1.remove("parts");
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t1));
        Map<String, Object> t2 = ScoreCodec.encode(s);
        t2.put("fmt", 99);
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t2));
        Map<String, Object> t3 = ScoreCodec.encode(s);
        voiceOf(t3).put("dur", new int[]{480});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t3));
        Map<String, Object> t4 = ScoreCodec.encode(s);
        voiceOf(t4).put("tie", new int[]{5});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t4));
        Map<String, Object> t5 = ScoreCodec.encode(s);
        t5.put("title", 5);
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t5));
        Map<String, Object> t6 = ScoreCodec.encode(s);
        voiceOf(t6).put("pc", new byte[]{1, 2});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t6));
        Map<String, Object> t7 = ScoreCodec.encode(s);
        t7.put("tempo", new int[]{0});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t7));
        Map<String, Object> t8 = ScoreCodec.encode(s);
        t8.put("timeSig", new int[]{0, 4, 3});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t8));
        Map<String, Object> t9 = ScoreCodec.encode(s);
        voiceOf(t9).put("spIdx", new int[]{0});
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.decode(t9)); // 缺 spVal
    }

    @Test
    void encodeRejectsValuesThatDoNotFitBytes() {
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.encode(single(ChordEvent.of(0, 480, 80, 200))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.encode(single(ChordEvent.of(0, 480, 200, 60))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.encode(single(new ChordEvent(0, 480,
                List.of(new NotePitch(60, new Spelling(9, 0), false, null)), 80, null, null))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCodec.encode(single(new RestEvent(0, 480, null,
                new NotatedValue(8, 0)))));
    }
}
