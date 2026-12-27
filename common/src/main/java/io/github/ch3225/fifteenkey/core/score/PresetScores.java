package io.github.ch3225.fifteenkey.core.score;

import io.github.ch3225.fifteenkey.core.score.PresetJson.Node;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 预置乐谱：把人类可读的 JSON 文本解析成 {@link Score}（纯 Java，不依赖 Minecraft）。
 * 文件格式见 {@code docs/notes/preset-scores.md}；文件位置 {@link #RESOURCE_DIR}{@code <id>.json}
 * （数据包目录布局，之后数据包可以同名覆盖或新增）。
 *
 * <p>错误一律抛 {@link PresetFormatException}，消息带文件名和行号。</p>
 */
public final class PresetScores {
    /** 格式版本（文件里的 {@code "format"} 字段，可省略，写了必须等于它）。 */
    public static final int FORMAT = 1;
    /** classpath 里预置乐谱所在目录（对应数据包路径 {@code data/fifteen_key_ensemble/preset_scores/}）。 */
    public static final String RESOURCE_DIR = "/data/fifteen_key_ensemble/preset_scores/";
    /**
     * 随 mod 内置的预置乐谱文件名（不含 .json）。<b>只给单元测试、离线渲染用</b>（纯 Java 没有数据包）；
     * 游戏里有哪些预置乐谱由数据包扫描 {@code data/<命名空间>/preset_scores/} 决定（见 forge 模块的 PresetScoreManager）。
     */
    public static final List<String> BUILTIN_IDS = List.of("twinkle", "auld_lang_syne");
    /** 数据包里预置乐谱所在的目录（{@code data/<命名空间>/preset_scores/<id>.json}）。 */
    public static final String DATA_DIR = "preset_scores";

    /**
     * 预置乐谱的概要（同步给客户端、做创造栏物品名和提示用）。
     *
     * @param id     预置 id（命名空间:名字，如 {@code fifteen_key_ensemble:twinkle}）
     * @param title  标题
     * @param author 作者（可为空）
     * @param credit 曲目来源
     * @param parts  各声部（顺序 = 总谱声部顺序）
     */
    public record Summary(String id, String title, String author, Credit credit, List<PartSummary> parts) {
        public Summary {
            parts = List.copyOf(parts);
        }
    }

    /**
     * 曲目来源（JSON 的 {@code "work"}、{@code "reference"}，都可省略）。
     *
     * @param work      原作：作曲家、作品、年代
     * @param reference 核对音符用的谱子和它的许可
     */
    public record Credit(String work, String reference) {
        public static final Credit NONE = new Credit("", "");
    }

    /**
     * 声部概要。
     *
     * @param name       声部名（可为空）
     * @param instrument Music Maker 乐器物品 id（如 {@code xercamusic:violin}）；编号不在内置表里时为空串
     */
    public record PartSummary(String name, String instrument) {
    }

    /** 由解析好的乐谱做概要。 */
    public static Summary summarize(String id, Score score, Credit credit) {
        List<PartSummary> ps = new ArrayList<>();
        for (Part p : score.parts()) {
            int i = p.defaultInstrument();
            String item = "";
            for (InstrumentInfo ii : INSTRUMENTS) if (ii.index() == i) item = ii.itemId();
            ps.add(new PartSummary(p.name(), item));
        }
        return new Summary(id, score.meta().title(), score.meta().author(), credit, ps);
    }

    /** 读预置文件里的曲目来源。 */
    public static Credit credit(String text, String source) {
        Map<String, Node> root = object(source, PresetJson.parse(text, source), "the file root");
        return new Credit(root.containsKey("work") ? string(source, root.get("work"), "work") : "",
                root.containsKey("reference") ? string(source, root.get("reference"), "reference") : "");
    }

    /**
     * Music Maker 乐器：物品 id、编号（= {@code Items.instruments} 下标 = {@code getInstrumentId()}）、可弹奏的 MIDI 范围。
     * 范围按 {@code 21 + 12·minOctave .. 21 + 12·(maxOctave+1) − 1} 算（同 {@code MusicMakerInstruments}）。
     */
    public record InstrumentInfo(String itemId, int index, int minMidi, int maxMidi) {
    }

    private static final String NS = "xercamusic:";
    // 与 Music Maker Items.java 的注册顺序和 (minOctave, maxOctave) 一致；预置乐谱数据校验用，游戏内以真实乐器为准。
    private static final String[] INS_NAMES = {"guitar", "lyre", "banjo", "drum", "cymbal", "drum_kit", "xylophone",
            "tubular_bell", "sansula", "violin", "cello", "flute", "saxophone", "god", "piano", "oboe",
            "redstone_guitar", "french_horn", "bass_guitar", "trumpet", "redstone_piano", "organ"};
    private static final int[][] INS_OCT = {{0, 6}, {1, 5}, {0, 4}, {1, 4}, {0, 4}, {0, 7}, {0, 5},
            {1, 4}, {1, 5}, {1, 5}, {0, 6}, {1, 6}, {0, 4}, {0, 5}, {0, 7}, {0, 4},
            {0, 5}, {0, 5}, {1, 4}, {2, 5}, {0, 6}, {1, 6}};
    private static final List<InstrumentInfo> INSTRUMENTS;

    static {
        List<InstrumentInfo> l = new ArrayList<>();
        for (int i = 0; i < INS_NAMES.length; i++) {
            l.add(new InstrumentInfo(NS + INS_NAMES[i], i, 21 + 12 * INS_OCT[i][0], 21 + 12 * (INS_OCT[i][1] + 1) - 1));
        }
        INSTRUMENTS = List.copyOf(l);
    }

    private static final Set<String> TOP_KEYS = Set.of("format", "title", "author", "work", "reference", "key", "time", "pickup", "bpm", "parts");
    private static final Set<String> PART_KEYS = Set.of("name", "instrument", "staff", "velocity", "bars", "lower");
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final Pattern TOKEN = Pattern.compile("([^/\\s]+)/(\\d+)(\\.{0,2})(t?)(~?)");
    private static final Pattern PITCH = Pattern.compile("([A-G])(#{0,2}|b{0,2})(-?\\d)");
    private static final Pattern FRACTION = Pattern.compile("(\\d+)/(\\d+)");
    private static final String[] MAJOR_KEYS = {"Cb", "Gb", "Db", "Ab", "Eb", "Bb", "F", "C", "G", "D", "A", "E", "B", "F#", "C#"};
    private static final String[] MINOR_KEYS = {"Ab", "Eb", "Bb", "F", "C", "G", "D", "A", "E", "B", "F#", "C#", "G#", "D#", "A#"};
    private static final int[] STEP_PC = {0, 2, 4, 5, 7, 9, 11};
    private static final int DEFAULT_VELOCITY = 90;

    private PresetScores() {
    }

    /** 所有可用的 Music Maker 乐器（按编号）。 */
    public static List<InstrumentInfo> instruments() {
        return INSTRUMENTS;
    }

    /** 按物品 id（如 {@code xercamusic:violin}）取乐器；不认识返回 null。 */
    public static InstrumentInfo instrument(String itemId) {
        for (InstrumentInfo i : INSTRUMENTS) {
            if (i.itemId().equals(itemId)) return i;
        }
        return null;
    }

    /** 读取并解析 classpath 里的预置乐谱 {@code RESOURCE_DIR + id + ".json"}。 */
    public static Score get(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("bad preset score id: " + id);
        }
        String name = id + ".json";
        try (InputStream in = PresetScores.class.getResourceAsStream(RESOURCE_DIR + name)) {
            if (in == null) throw new IllegalArgumentException("no preset score resource " + RESOURCE_DIR + name);
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), name);
        } catch (IOException e) {
            throw new PresetFormatException(name, 0, "cannot read: " + e.getMessage());
        }
    }

    /**
     * 解析预置乐谱 JSON。
     *
     * @param text   文件内容
     * @param source 报错时显示的文件名
     */
    public static Score parse(String text, String source) {
        Node rootNode = PresetJson.parse(text, source);
        Map<String, Node> root = object(source, rootNode, "the file root");
        checkKeys(source, root, TOP_KEYS, "the file root");

        Node fmt = root.get("format");
        if (fmt != null && !(fmt.value() instanceof Double d && d == FORMAT)) {
            throw new PresetFormatException(source, fmt.line(), "unsupported \"format\" (this reader supports " + FORMAT + ")");
        }
        String title = string(source, require(source, rootNode, root, "title"), "title");
        String author = root.containsKey("author") ? string(source, root.get("author"), "author") : "";

        int fifths = root.containsKey("key") ? parseKey(source, root.get("key")) : 0;
        int[] time = root.containsKey("time") ? fraction(source, root.get("time"), "time") : new int[]{4, 4};
        int[] pickup = root.containsKey("pickup") ? fraction(source, root.get("pickup"), "pickup") : null;
        Node bpmNode = require(source, rootNode, root, "bpm");
        if (!(bpmNode.value() instanceof Double bpm) || bpm < 20 || bpm > 300) {
            throw new PresetFormatException(source, bpmNode.line(), "\"bpm\" must be a number between 20 and 300");
        }

        int mainBar = time[0] * 4 * Score.PPQ / time[1];
        // 弱起：分数 pickup 换成 tick；每个声部的第 1 条 bars 就是弱起小节（模型里是 Score 级的 pickupTicks）
        int firstBar = pickup != null ? pickup[0] * 4 * Score.PPQ / pickup[1] : mainBar;
        if (pickup != null && firstBar >= mainBar) {
            throw new PresetFormatException(source, root.get("pickup").line(), "\"pickup\" must be shorter than one bar");
        }
        TimeSigMap timeSigs;
        TempoMap tempo;
        KeySigMap keySigs;
        try {
            timeSigs = new TimeSigMap(List.of(new TimeSigMap.Change(0, time[0], time[1])), pickup != null ? firstBar : 0);
            tempo = TempoMap.constant((int) Math.round(bpm * 100));
            keySigs = fifths == 0 ? KeySigMap.C_MAJOR : new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
        } catch (IllegalArgumentException e) {
            throw new PresetFormatException(source, rootNode.line(), e.getMessage());
        }
        Node partsNode = require(source, rootNode, root, "parts");
        if (!(partsNode.value() instanceof List<?> partList) || partList.isEmpty()) {
            throw new PresetFormatException(source, partsNode.line(), "\"parts\" must be a non-empty array");
        }
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < partList.size(); i++) {
            parts.add(parsePart(source, (Node) partList.get(i), i + 1, fifths, firstBar, mainBar));
        }
        Score score = new Score(new ScoreMeta(title, author, 1), tempo, timeSigs, keySigs, parts);
        List<String> problems = score.validate();
        if (!problems.isEmpty()) {
            throw new PresetFormatException(source, 0, "the score is not valid: " + problems);
        }
        return score;
    }

    // ------------------------------------------------------------------ 声部

    private static Part parsePart(String source, Node node, int number, int fifths, int firstBar, int mainBar) {
        String where = "part " + number;
        Map<String, Node> m = object(source, node, where);
        checkKeys(source, m, PART_KEYS, where);
        String name = m.containsKey("name") ? string(source, m.get("name"), where + " \"name\"") : "";
        if (!name.isEmpty()) where += " \"" + name + "\"";

        Node insNode = require(source, node, m, "instrument");
        String insId = string(source, insNode, where + " \"instrument\"");
        InstrumentInfo ins = instrument(insId);
        if (ins == null) {
            throw new PresetFormatException(source, insNode.line(), where + ": unknown instrument \"" + insId
                    + "\" (expected one of xercamusic:guitar, xercamusic:piano, xercamusic:violin, ...; see preset-scores.md)");
        }
        StaffType staff = StaffType.SINGLE_TREBLE;
        if (m.containsKey("staff")) {
            Node sn = m.get("staff");
            String s = string(source, sn, where + " \"staff\"");
            staff = switch (s) {
                case "treble" -> StaffType.SINGLE_TREBLE;
                case "bass" -> StaffType.SINGLE_BASS;
                case "grand" -> StaffType.GRAND;
                default -> throw new PresetFormatException(source, sn.line(),
                        where + ": \"staff\" must be \"treble\", \"bass\" or \"grand\" (found \"" + s + "\")");
            };
        }
        int velocity = DEFAULT_VELOCITY;
        if (m.containsKey("velocity")) {
            Node vn = m.get("velocity");
            if (!(vn.value() instanceof Double v) || v < 1 || v > 127 || v != Math.rint(v)) {
                throw new PresetFormatException(source, vn.line(), where + ": \"velocity\" must be an integer 1..127");
            }
            velocity = v.intValue();
        }
        Node barsNode = require(source, node, m, "bars");
        List<Event> events = parseBars(source, barsNode, where, "bars", -1, firstBar, mainBar, fifths, velocity, ins);
        Node lowerNode = m.get("lower");
        if (staff != StaffType.GRAND) {
            if (lowerNode != null) {
                throw new PresetFormatException(source, lowerNode.line(),
                        where + ": \"lower\" (the bars of the lower staff) is only for \"staff\": \"grand\"");
            }
            return new Part(name, ins.index(), staff, List.of(new Voice(0, events)));
        }
        // 两行：bars 是上面一行，lower 是下面一行，小节数相同。哪个音写在哪一行由编曲的人按角色定，不按音高自动分（决策 #51）
        if (lowerNode == null) {
            throw new PresetFormatException(source, node.line(), where
                    + ": \"staff\": \"grand\" needs \"lower\", the bars of the lower staff (\"bars\" is the upper staff)");
        }
        int barCount = ((List<?>) barsNode.value()).size();
        List<Event> lower = parseBars(source, lowerNode, where, "lower", barCount, firstBar, mainBar, fifths, velocity, ins);
        List<Voice> voices = new ArrayList<>();
        if (!events.isEmpty()) voices.add(new Voice(0, events));
        if (!lower.isEmpty()) voices.add(new Voice(1, lower));
        return new Part(name, ins.index(), staff, voices);
    }

    /**
     * 解析一行谱表的全部小节（{@code key} = "bars" 或 "lower"），返回这条旋律线的事件。
     *
     * @param barCount 必须正好有这么多小节（"lower" 要和 "bars" 一样多）；−1 = 不限
     */
    private static List<Event> parseBars(String source, Node barsNode, String where, String key, int barCount, int firstBar,
                                         int mainBar, int fifths, int velocity, InstrumentInfo ins) {
        if (!(barsNode.value() instanceof List<?> bars) || bars.isEmpty()) {
            throw new PresetFormatException(source, barsNode.line(), where + ": \"" + key + "\" must be a non-empty array of strings");
        }
        if (barCount >= 0 && bars.size() != barCount) {
            throw new PresetFormatException(source, barsNode.line(), where + ": \"" + key + "\" has " + bars.size()
                    + " bars but \"bars\" has " + barCount + " (both staves need the same number of bars)");
        }
        String staffName = key.equals("bars") ? "" : " (" + key + " staff)";

        List<Event> events = new ArrayList<>();
        int[] triplet = {0, 0};   // {当前三连音组已有的 tick, 组编号}
        int barStart = 0;
        int written = 0; // 写到哪了（最后一小节不满时停在写完的地方）
        for (int b = 0; b < bars.size(); b++) {
            Node bn = (Node) bars.get(b);
            String bw = where + staffName + " bar " + (b + 1);
            if (!(bn.value() instanceof String text)) {
                throw new PresetFormatException(source, bn.line(), bw + ": a bar must be a string such as \"C4/4 D4/4 E4/2\"");
            }
            int barLen = b == 0 ? firstBar : mainBar;
            int t = barStart;
            String[] tokens = text.trim().isEmpty() ? new String[0] : text.trim().split("\\s+");
            if (tokens.length == 0) {
                throw new PresetFormatException(source, bn.line(), bw + ": empty bar (write a rest such as \"r/1\")");
            }
            for (String tok : tokens) {
                t = parseToken(source, bn.line(), bw, tok, t, barStart + barLen, fifths, velocity, ins, triplet, events);
            }
            if (triplet[0] != 0) {
                throw new PresetFormatException(source, bn.line(), bw + ": the triplet group is incomplete (three notes such as C5/8t fill the time of two)");
            }
            boolean last = b == bars.size() - 1;
            if (t < barStart + barLen && !last) {
                throw new PresetFormatException(source, bn.line(), bw + ": bar is " + ((t - barStart) * 1.0 / Score.PPQ)
                        + " beats long but should be " + (barLen * 1.0 / Score.PPQ)
                        + " (only the last bar may be short; fill the rest with a rest)");
            }
            written = t;
            barStart += barLen;
        }
        // 结尾的整小节休止算进曲长：空隙平时不存，这里存成一个显式休止。编曲用它在收尾之后留出空小节，
        // 不然一播完就停、循环时马上接下一遍。不满一小节的结尾休止照旧不存（曲长本来就算到小节线）。
        int lastEnd = events.isEmpty() ? 0 : events.get(events.size() - 1).endTick();
        int restStart = lastEnd <= 0 ? 0 : lastEnd <= firstBar ? firstBar
                : firstBar + (lastEnd - firstBar + mainBar - 1) / mainBar * mainBar;
        if (written > restStart) {
            events.add(RestEvent.of(restStart, written - restStart));
        }
        return events;
    }

    /** 解析一个记号，把事件加到 events，返回新的 tick。 */
    private static int parseToken(String source, int line, String bw, String tok, int tick, int barEnd, int fifths,
                                  int velocity, InstrumentInfo ins, int[] triplet, List<Event> events) {
        String tw = bw + " token \"" + tok + "\"";
        Matcher m = TOKEN.matcher(tok);
        if (!m.matches()) {
            throw new PresetFormatException(source, line, tw + ": expected pitch/duration such as C4/4, C4/4. , C4+E4/2, r/8 or C4/2~");
        }
        int den = Integer.parseInt(m.group(2));
        if (den < 1 || den > 64 || (den & (den - 1)) != 0) {
            throw new PresetFormatException(source, line, tw + ": the duration denominator must be 1, 2, 4, 8, 16, 32 or 64");
        }
        int dots = m.group(3).length();
        int base = 4 * Score.PPQ / den;
        int dur = base;
        int piece = base;
        for (int d = 0; d < dots; d++) {
            if (piece % 2 != 0) throw new PresetFormatException(source, line, tw + ": too many dots for this duration");
            piece /= 2;
            dur += piece;
        }
        boolean tri = !m.group(4).isEmpty();
        if (tri) {
            if (dots > 0) throw new PresetFormatException(source, line, tw + ": a triplet note cannot be dotted");
            if (den > 32) throw new PresetFormatException(source, line, tw + ": triplets shorter than 1/32 are not supported");
            dur = base * 2 / 3;
        } else if (triplet[0] != 0) {
            throw new PresetFormatException(source, line, tw + ": the triplet group before this token is incomplete");
        }
        if (tick + dur > barEnd) {
            throw new PresetFormatException(source, line, tw + ": overflows the bar by "
                    + ((tick + dur - barEnd) * 1.0 / Score.PPQ) + " beat(s); check that the notes in the bar add up");
        }
        boolean tie = !m.group(5).isEmpty();
        String ps = m.group(1);
        if (ps.equals("r")) {
            if (tie) throw new PresetFormatException(source, line, tw + ": a rest cannot be tied");
            if (tri) throw new PresetFormatException(source, line, tw + ": rests inside a triplet are not supported");
            return tick + dur;
        }
        List<NotePitch> pitches = new ArrayList<>();
        for (String p : ps.split("\\+", -1)) {
            Matcher pm = PITCH.matcher(p);
            if (!pm.matches()) {
                throw new PresetFormatException(source, line, tw + ": bad pitch \"" + p
                        + "\" (letter A-G, optional # or b, octave number; C4 = middle C)");
            }
            int step = "CDEFGAB".indexOf(pm.group(1).charAt(0));
            String acc = pm.group(2);
            int alter = acc.isEmpty() ? 0 : (acc.charAt(0) == '#' ? acc.length() : -acc.length());
            int midi = 12 * (Integer.parseInt(pm.group(3)) + 1) + STEP_PC[step] + alter;
            if (midi < ins.minMidi() || midi > ins.maxMidi()) {
                throw new PresetFormatException(source, line, tw + ": pitch " + p + " (midi " + midi + ") is outside the range of "
                        + ins.itemId() + " (midi " + ins.minMidi() + ".." + ins.maxMidi() + ")");
            }
            Spelling sp = new Spelling(step, alter);
            if (sp.equals(Spelling.auto(midi, fifths))) sp = null;
            pitches.add(new NotePitch(midi, sp, tie, null));
        }
        Tuplet tuplet = null;
        NotatedValue notated = null;
        if (tri) {
            tuplet = new Tuplet(3, 2, triplet[1]);
            notated = new NotatedValue(Integer.numberOfTrailingZeros(den), 0);
            triplet[0] += dur;
            // 凑成一个普通时值（八分、四分、二分…）时这一组就结束
            int whole = 4 * Score.PPQ;
            if (whole % triplet[0] == 0 && Integer.bitCount(whole / triplet[0]) == 1) {
                triplet[0] = 0;
                triplet[1]++;
            }
        }
        events.add(new ChordEvent(tick, dur, pitches, velocity, tuplet, notated));
        return tick + dur;
    }

    // ------------------------------------------------------------------ 字段工具

    private static Node require(String source, Node parent, Map<String, Node> m, String key) {
        Node n = m.get(key);
        if (n == null) throw new PresetFormatException(source, parent.line(), "missing field \"" + key + "\"");
        return n;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Node> object(String source, Node n, String what) {
        if (!(n.value() instanceof Map<?, ?> m)) throw new PresetFormatException(source, n.line(), what + " must be a JSON object");
        return (Map<String, Node>) m;
    }

    private static void checkKeys(String source, Map<String, Node> m, Set<String> allowed, String what) {
        for (Map.Entry<String, Node> e : m.entrySet()) {
            String k = e.getKey();
            if (!allowed.contains(k) && !k.startsWith("_")) {
                throw new PresetFormatException(source, e.getValue().line(), "unknown field \"" + k + "\" in " + what
                        + " (allowed: " + new java.util.TreeSet<>(allowed) + "; names starting with _ are ignored comments)");
            }
        }
    }

    private static String string(String source, Node n, String what) {
        if (!(n.value() instanceof String s)) throw new PresetFormatException(source, n.line(), what + " must be a string");
        return s;
    }

    private static int[] fraction(String source, Node n, String what) {
        String s = string(source, n, "\"" + what + "\"");
        Matcher m = FRACTION.matcher(s.trim());
        if (!m.matches()) throw new PresetFormatException(source, n.line(), "\"" + what + "\" must look like \"4/4\" (found \"" + s + "\")");
        return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
    }

    /** 调号：整数（升降号数 −7..7）或大调/小调名，如 "C"、"F"、"Bb"、"Am"、"F#m"。 */
    private static int parseKey(String source, Node n) {
        if (n.value() instanceof Double d) {
            if (d != Math.rint(d) || d < -7 || d > 7) {
                throw new PresetFormatException(source, n.line(), "\"key\" as a number must be an integer -7..7 (sharps positive)");
            }
            return d.intValue();
        }
        String s = string(source, n, "\"key\"").trim();
        boolean minor = s.endsWith("m");
        String name = minor ? s.substring(0, s.length() - 1) : s;
        String[] table = minor ? MINOR_KEYS : MAJOR_KEYS;
        for (int i = 0; i < table.length; i++) {
            if (table[i].equals(name)) return i - 7;
        }
        throw new PresetFormatException(source, n.line(), "unknown key \"" + s + "\" (use e.g. \"C\", \"F\", \"Bb\", \"Am\", or a number -7..7)");
    }
}
