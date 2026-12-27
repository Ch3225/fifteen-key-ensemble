package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 乐谱 ↔ 中立树结构（与 Minecraft 无关）。树里只有 Integer / Long / String / byte[] / int[] / List / Map，
 * 可一一对应到 NBT（IntTag / LongTag / StringTag / ByteArrayTag / IntArrayTag / ListTag / CompoundTag）；
 * List 里只放 Map（NBT 列表要求元素同类）；布尔值存为 0/1。
 *
 * <h2>布局（格式 {@value #FORMAT}）</h2>
 * <pre>
 * 根:     fmt, title, author, ver,
 *         tempo int[]{tick,bpm100}*, ramps int[]{tick,end,bpm0,bpm1}*（空则省略）,
 *         timeSig int[]{measure,num,den}*（measure = 整小节号，不数弱起小节）,
 *         pickup int（弱起小节长度 tick，格式 2 起；没有弱起则省略，读到格式 1 / 省略 = 0）, keySig int[]{tick,fifths}*, parts List
 * 声部:   name, ins, staves(StaffType.code), dyn int[]{tick,code}*, hairpins int[]{tick,end,cresc}*（空则省略）, voices List
 * 旋律线（按列存储，第 i 个事件对应各数组第 i 项）:
 *         staff, dt int[]（与上一事件起点之差，首个相对 0）, dur int[],
 *         pc byte[]（和弦音数，按无符号读；0 = 休止）, pitch byte[]（所有和弦音依次展开）, vel byte[]（休止为 0）
 *   稀疏侧表（空则省略；“音下标”指 pitch 数组中的位置）:
 *         spIdx int[] + spVal byte[]（step×5 + alter+2）    音下标
 *         tie int[]                                       音下标（tieNext = true）
 *         glIdx int[] + glTo byte[] + glType byte[]       音下标
 *         tup int[]{event,actual,normal,groupId}*          事件下标
 *         ntIdx int[] + ntVal byte[]（type×4 + dots）       事件下标
 * </pre>
 * 编码要求装进字节的字段在范围内（midi、velocity、滑音目标 0..127，拼写与记谱值合法，和弦 ≤ 255 音），
 * 否则抛 {@link IllegalArgumentException}，建议先 {@link Score#validate()}。其余字段（tick、时长、连音等）原样保存，
 * 因此 decode(encode(s)) 与 s 完全相等。解码遇到结构错误抛 {@link IllegalArgumentException}。
 */
public final class ScoreCodec {
    /** 当前格式版本。 */
    public static final int FORMAT = 2;
    /** 仍能读取的最早格式（格式 1 没有 pickup 字段，读出来弱起 = 0）。 */
    public static final int MIN_FORMAT = 1;

    private ScoreCodec() {
    }

    // ---------------- 编码 ----------------

    public static Map<String, Object> encode(Score score) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("fmt", FORMAT);
        root.put("title", score.meta().title());
        root.put("author", score.meta().author());
        root.put("ver", score.meta().version());
        IntList tempo = new IntList();
        for (TempoMap.Point p : score.tempo().points()) tempo.add(p.tick(), p.bpm100());
        root.put("tempo", tempo.toArray());
        IntList ramps = new IntList();
        for (TempoMap.Ramp r : score.tempo().ramps()) ramps.add(r.tick(), r.endTick(), r.bpm0x100(), r.bpm1x100());
        putIfAny(root, "ramps", ramps);
        IntList ts = new IntList();
        for (TimeSigMap.Change c : score.timeSigs().changes()) ts.add(c.measure(), c.num(), c.den());
        root.put("timeSig", ts.toArray());
        if (score.timeSigs().pickupTicks() > 0) root.put("pickup", score.timeSigs().pickupTicks());
        IntList ks = new IntList();
        for (KeySigMap.Change c : score.keySigs().changes()) ks.add(c.tick(), c.fifths());
        root.put("keySig", ks.toArray());
        List<Object> parts = new ArrayList<>();
        for (Part p : score.parts()) parts.add(encodePart(p));
        root.put("parts", parts);
        return root;
    }

    private static Map<String, Object> encodePart(Part p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.name());
        m.put("ins", p.defaultInstrument());
        m.put("staves", p.staffType().code());
        IntList dyn = new IntList();
        for (DynamicMark d : p.dynamics()) dyn.add(d.tick(), d.level().code());
        putIfAny(m, "dyn", dyn);
        IntList hp = new IntList();
        for (Hairpin h : p.hairpins()) hp.add(h.tick(), h.endTick(), h.crescendo() ? 1 : 0);
        putIfAny(m, "hairpins", hp);
        List<Object> voices = new ArrayList<>();
        for (Voice v : p.voices()) voices.add(encodeVoice(v));
        m.put("voices", voices);
        return m;
    }

    private static Map<String, Object> encodeVoice(Voice v) {
        List<Event> ev = v.events();
        int n = ev.size();
        int total = 0;
        for (Event e : ev) {
            if (e instanceof ChordEvent c) total += c.pitches().size();
        }
        int[] dt = new int[n];
        int[] dur = new int[n];
        byte[] pc = new byte[n];
        byte[] vel = new byte[n];
        byte[] pitch = new byte[total];
        IntList spIdx = new IntList();
        IntList tie = new IntList();
        IntList glIdx = new IntList();
        IntList tup = new IntList();
        IntList ntIdx = new IntList();
        ByteList spVal = new ByteList();
        ByteList glTo = new ByteList();
        ByteList glType = new ByteList();
        ByteList ntVal = new ByteList();
        int prev = 0;
        int k = 0;
        for (int i = 0; i < n; i++) {
            Event e = ev.get(i);
            dt[i] = e.tick() - prev;
            prev = e.tick();
            dur[i] = e.duration();
            if (e instanceof ChordEvent c) {
                int cnt = c.pitches().size();
                if (cnt > 255) throw new IllegalArgumentException("chord with more than 255 pitches");
                pc[i] = (byte) cnt;
                vel[i] = byteOf(c.velocity(), "velocity");
                for (NotePitch p : c.pitches()) {
                    pitch[k] = byteOf(p.midi(), "pitch");
                    Spelling s = p.spelling();
                    if (s != null) {
                        if (!s.isValid()) throw new IllegalArgumentException("invalid spelling " + s);
                        spIdx.add(k);
                        spVal.add(s.step() * 5 + s.alter() + 2);
                    }
                    if (p.tieNext()) tie.add(k);
                    Glissando g = p.gliss();
                    if (g != null) {
                        glIdx.add(k);
                        glTo.add(byteOf(g.targetMidi(), "glissando target"));
                        glType.add(g.type().code());
                    }
                    k++;
                }
            }
            Tuplet t = e.tuplet();
            if (t != null) tup.add(i, t.actual(), t.normal(), t.groupId());
            NotatedValue nv = e.notated();
            if (nv != null) {
                if (!nv.isValid()) throw new IllegalArgumentException("invalid notated value " + nv);
                ntIdx.add(i);
                ntVal.add(nv.type() * 4 + nv.dots());
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staff", v.staff());
        m.put("dt", dt);
        m.put("dur", dur);
        m.put("pc", pc);
        m.put("pitch", pitch);
        m.put("vel", vel);
        putIfAny(m, "spIdx", spIdx);
        putIfAny(m, "spVal", spVal);
        putIfAny(m, "tie", tie);
        putIfAny(m, "glIdx", glIdx);
        putIfAny(m, "glTo", glTo);
        putIfAny(m, "glType", glType);
        putIfAny(m, "tup", tup);
        putIfAny(m, "ntIdx", ntIdx);
        putIfAny(m, "ntVal", ntVal);
        return m;
    }

    private static byte byteOf(int v, String what) {
        if (v < 0 || v > 127) throw new IllegalArgumentException(what + " out of range 0..127: " + v);
        return (byte) v;
    }

    private static void putIfAny(Map<String, Object> m, String key, IntList l) {
        if (!l.isEmpty()) m.put(key, l.toArray());
    }

    private static void putIfAny(Map<String, Object> m, String key, ByteList l) {
        if (!l.isEmpty()) m.put(key, l.toArray());
    }

    // ---------------- 解码 ----------------

    public static Score decode(Map<String, ?> root) {
        int fmt = intOf(root, "fmt");
        if (fmt < MIN_FORMAT || fmt > FORMAT) throw new IllegalArgumentException("unsupported score format " + fmt);
        ScoreMeta meta = new ScoreMeta(strOf(root, "title"), strOf(root, "author"), intOf(root, "ver"));

        int[] tp = intsOf(root, "tempo");
        tuples(tp, 2, "tempo");
        List<TempoMap.Point> points = new ArrayList<>();
        for (int i = 0; i < tp.length; i += 2) points.add(new TempoMap.Point(tp[i], tp[i + 1]));
        int[] rp = optInts(root, "ramps");
        tuples(rp, 4, "ramps");
        List<TempoMap.Ramp> ramps = new ArrayList<>();
        for (int i = 0; i < rp.length; i += 4) ramps.add(new TempoMap.Ramp(rp[i], rp[i + 1], rp[i + 2], rp[i + 3]));

        int[] ts = intsOf(root, "timeSig");
        tuples(ts, 3, "timeSig");
        List<TimeSigMap.Change> tsc = new ArrayList<>();
        for (int i = 0; i < ts.length; i += 3) tsc.add(new TimeSigMap.Change(ts[i], ts[i + 1], ts[i + 2]));
        // 弱起小节长度（格式 2 起；省略 = 0）
        int pickup = root.containsKey("pickup") ? intOf(root, "pickup") : 0;
        int[] ks = intsOf(root, "keySig");
        tuples(ks, 2, "keySig");
        List<KeySigMap.Change> ksc = new ArrayList<>();
        for (int i = 0; i < ks.length; i += 2) ksc.add(new KeySigMap.Change(ks[i], ks[i + 1]));

        List<Part> parts = new ArrayList<>();
        for (Object o : listOf(root, "parts")) parts.add(decodePart(compound(o, "part")));
        return new Score(meta, new TempoMap(points, ramps), new TimeSigMap(tsc, pickup), new KeySigMap(ksc), parts);
    }

    private static Part decodePart(Map<String, ?> m) {
        String name = strOf(m, "name");
        int ins = intOf(m, "ins");
        StaffType st = StaffType.fromCode(intOf(m, "staves"));
        int[] dyn = optInts(m, "dyn");
        tuples(dyn, 2, "dyn");
        List<DynamicMark> dynamics = new ArrayList<>();
        for (int i = 0; i < dyn.length; i += 2) dynamics.add(new DynamicMark(dyn[i], Dynamic.fromCode(dyn[i + 1])));
        int[] hp = optInts(m, "hairpins");
        tuples(hp, 3, "hairpins");
        List<Hairpin> hairpins = new ArrayList<>();
        for (int i = 0; i < hp.length; i += 3) hairpins.add(new Hairpin(hp[i], hp[i + 1], hp[i + 2] != 0));
        List<Voice> voices = new ArrayList<>();
        for (Object o : listOf(m, "voices")) voices.add(decodeVoice(compound(o, "voice")));
        return new Part(name, ins, st, voices, dynamics, hairpins);
    }

    private static Voice decodeVoice(Map<String, ?> m) {
        int staff = intOf(m, "staff");
        int[] dt = intsOf(m, "dt");
        int[] dur = intsOf(m, "dur");
        byte[] pc = bytesOf(m, "pc");
        byte[] pitch = bytesOf(m, "pitch");
        byte[] vel = bytesOf(m, "vel");
        int n = dt.length;
        if (dur.length != n || pc.length != n || vel.length != n) {
            throw new IllegalArgumentException("voice column lengths differ");
        }
        int total = 0;
        for (byte b : pc) total += Byte.toUnsignedInt(b);
        if (total != pitch.length) throw new IllegalArgumentException("pitch count mismatch");

        Spelling[] sp = new Spelling[total];
        int[] spIdx = optInts(m, "spIdx");
        byte[] spVal = optBytes(m, "spVal");
        if (spIdx.length != spVal.length) throw new IllegalArgumentException("spelling table lengths differ");
        for (int i = 0; i < spIdx.length; i++) {
            int v = spVal[i];
            if (v < 0 || v > 34) throw new IllegalArgumentException("bad spelling code " + v);
            sp[index(spIdx[i], total, "spIdx")] = new Spelling(v / 5, v % 5 - 2);
        }
        boolean[] tie = new boolean[total];
        for (int k : optInts(m, "tie")) tie[index(k, total, "tie")] = true;
        Glissando[] gl = new Glissando[total];
        int[] glIdx = optInts(m, "glIdx");
        byte[] glTo = optBytes(m, "glTo");
        byte[] glType = optBytes(m, "glType");
        if (glIdx.length != glTo.length || glIdx.length != glType.length) {
            throw new IllegalArgumentException("glissando table lengths differ");
        }
        for (int i = 0; i < glIdx.length; i++) {
            gl[index(glIdx[i], total, "glIdx")] = new Glissando(glTo[i], Glissando.Type.fromCode(glType[i]));
        }
        Tuplet[] tu = new Tuplet[n];
        int[] tup = optInts(m, "tup");
        tuples(tup, 4, "tup");
        for (int i = 0; i < tup.length; i += 4) {
            tu[index(tup[i], n, "tup")] = new Tuplet(tup[i + 1], tup[i + 2], tup[i + 3]);
        }
        NotatedValue[] nt = new NotatedValue[n];
        int[] ntIdx = optInts(m, "ntIdx");
        byte[] ntVal = optBytes(m, "ntVal");
        if (ntIdx.length != ntVal.length) throw new IllegalArgumentException("notated table lengths differ");
        for (int i = 0; i < ntIdx.length; i++) {
            int v = ntVal[i];
            if (v < 0) throw new IllegalArgumentException("bad notated code " + v);
            nt[index(ntIdx[i], n, "ntIdx")] = new NotatedValue(v / 4, v % 4);
        }

        List<Event> events = new ArrayList<>(n);
        int tick = 0;
        int k = 0;
        for (int i = 0; i < n; i++) {
            tick += dt[i];
            int cnt = Byte.toUnsignedInt(pc[i]);
            if (cnt == 0) {
                events.add(new RestEvent(tick, dur[i], tu[i], nt[i]));
            } else {
                List<NotePitch> ps = new ArrayList<>(cnt);
                for (int j = 0; j < cnt; j++, k++) ps.add(new NotePitch(pitch[k], sp[k], tie[k], gl[k]));
                events.add(new ChordEvent(tick, dur[i], ps, vel[i], tu[i], nt[i]));
            }
        }
        return new Voice(staff, events);
    }

    private static Object req(Map<String, ?> m, String key) {
        Object v = m.get(key);
        if (v == null) throw new IllegalArgumentException("missing '" + key + "'");
        return v;
    }

    private static int intOf(Map<String, ?> m, String key) {
        Object v = req(m, key);
        if (v instanceof Integer || v instanceof Short || v instanceof Byte) return ((Number) v).intValue();
        throw new IllegalArgumentException("'" + key + "' is not an int");
    }

    private static String strOf(Map<String, ?> m, String key) {
        if (req(m, key) instanceof String s) return s;
        throw new IllegalArgumentException("'" + key + "' is not a string");
    }

    private static int[] intsOf(Map<String, ?> m, String key) {
        if (req(m, key) instanceof int[] a) return a;
        throw new IllegalArgumentException("'" + key + "' is not an int array");
    }

    private static int[] optInts(Map<String, ?> m, String key) {
        return m.containsKey(key) ? intsOf(m, key) : new int[0];
    }

    private static byte[] bytesOf(Map<String, ?> m, String key) {
        if (req(m, key) instanceof byte[] a) return a;
        throw new IllegalArgumentException("'" + key + "' is not a byte array");
    }

    private static byte[] optBytes(Map<String, ?> m, String key) {
        return m.containsKey(key) ? bytesOf(m, key) : new byte[0];
    }

    private static List<?> listOf(Map<String, ?> m, String key) {
        if (req(m, key) instanceof List<?> l) return l;
        throw new IllegalArgumentException("'" + key + "' is not a list");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> compound(Object o, String what) {
        if (o instanceof Map<?, ?> m) return (Map<String, ?>) m;
        throw new IllegalArgumentException(what + " is not a compound");
    }

    private static void tuples(int[] a, int size, String key) {
        if (a.length % size != 0) {
            throw new IllegalArgumentException("'" + key + "' length " + a.length + " is not a multiple of " + size);
        }
    }

    private static int index(int i, int limit, String key) {
        if (i < 0 || i >= limit) throw new IllegalArgumentException("'" + key + "' index " + i + " out of range");
        return i;
    }

    // ---------------- 大小估算 ----------------

    /** 编码后按未压缩 NBT 计的字节数（与 NbtIo 写出的未压缩大小一致；存盘/网络通常还会再压缩）。 */
    public static int estimateBytes(Score score) {
        return nbtSize(encode(score));
    }

    /** 中立树作为根 CompoundTag（空名字）写出的字节数。 */
    static int nbtSize(Map<String, ?> root) {
        return 1 + 2 + compoundPayload(root);
    }

    private static int compoundPayload(Map<String, ?> m) {
        int size = 1; // TAG_End
        for (Map.Entry<String, ?> e : m.entrySet()) {
            size += 1 + 2 + utfLen(e.getKey()) + payload(e.getValue());
        }
        return size;
    }

    @SuppressWarnings("unchecked")
    private static int payload(Object v) {
        if (v instanceof Integer) return 4;
        if (v instanceof Long) return 8;
        if (v instanceof String s) return 2 + utfLen(s);
        if (v instanceof byte[] b) return 4 + b.length;
        if (v instanceof int[] a) return 4 + 4 * a.length;
        if (v instanceof List<?> l) {
            int size = 1 + 4;
            for (Object o : l) size += payload(o);
            return size;
        }
        if (v instanceof Map<?, ?> m) return compoundPayload((Map<String, ?>) m);
        throw new IllegalArgumentException("unsupported value " + (v == null ? "null" : v.getClass().getName()));
    }

    /** Java 修改版 UTF-8 的字节数（NBT 字符串使用它）。 */
    private static int utfLen(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            n += (c >= 1 && c <= 0x7F) ? 1 : (c <= 0x7FF ? 2 : 3);
        }
        return n;
    }

    // ---------------- 小工具 ----------------

    private static final class IntList {
        private int[] a = new int[16];
        private int n;

        void add(int... vs) {
            for (int v : vs) {
                if (n == a.length) a = Arrays.copyOf(a, n * 2);
                a[n++] = v;
            }
        }

        boolean isEmpty() {
            return n == 0;
        }

        int[] toArray() {
            return Arrays.copyOf(a, n);
        }
    }

    private static final class ByteList {
        private byte[] a = new byte[16];
        private int n;

        void add(int v) {
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = (byte) v;
        }

        boolean isEmpty() {
            return n == 0;
        }

        byte[] toArray() {
            return Arrays.copyOf(a, n);
        }
    }
}
