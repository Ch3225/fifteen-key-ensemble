package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.TestPaths;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 界面测试与离线截图共用的假宿主、假时钟、假画布和样例乐谱。 */
final class UiFixtures {
    /** 语言文件目录；系统属性 fifteen_key_ensemble.langDir 可改（私有副本构建时用）。 */
    static final Path LANG_DIR = TestPaths.langDir();
    static final Path ATLAS = TestPaths.glyphAtlas();
    static final int Q = 480, H = 960, W = 1920;

    private UiFixtures() {
    }

    /** 记录所有调用的宿主。乐器 22 件（有长名字、有中文）。 */
    static final class FakeHost implements EditorHost {
        final List<String> calls = new ArrayList<>();
        final List<Score> saved = new ArrayList<>();
        final List<InstrumentInfo> instruments = new ArrayList<>();

        FakeHost() {
            String[] names = {"竖琴", "Piano", "Banjo", "长笛", "Guitar (nylon string, warm)", "小提琴", "Cello",
                    "Bass Guitar", "Saxophone", "钟琴 Glockenspiel", "Trumpet", "Drum Kit", "Xylophone", "Ocarina",
                    "古筝", "Electric Guitar with Overdrive Distortion", "Harmonica", "Sitar", "笙", "Music Box",
                    "Pan Flute", "Synth Pad 1 (very long instrument name)"};
            for (int i = 0; i < names.length; i++) {
                int min = i == 3 ? 60 : 21, max = i == 3 ? 96 : 116;
                instruments.add(new InstrumentInfo(i, names[i], min, max));
            }
        }

        @Override
        public List<InstrumentInfo> instruments() {
            return instruments;
        }

        @Override
        public void noteOn(int instrumentId, int midi, int velocity) {
            calls.add("on " + instrumentId + " " + midi + " " + velocity);
        }

        @Override
        public void noteOff(int instrumentId, int midi) {
            calls.add("off " + instrumentId + " " + midi);
        }

        @Override
        public void allNotesOff() {
            calls.add("alloff");
        }

        @Override
        public void save(Score score) {
            calls.add("save");
            saved.add(score);
        }

        @Override
        public void close() {
            calls.add("close");
        }

        /** heldModifiers 报告的值；-1 = 外壳不知道（界面用按键事件记下的状态）。 */
        int held = -1;

        @Override
        public int heldModifiers() {
            return held;
        }

        /** library 报告的曲库；默认外壳不知道（界面不显示曲库和署名）。 */
        LibraryView library = LibraryView.UNKNOWN;

        @Override
        public LibraryView library() {
            return library;
        }

        @Override
        public void sign(Score score, boolean update) {
            calls.add(update ? "sign update" : "sign new");
            saved.add(score);
        }

        @Override
        public void takeFromLibrary(UUID piece) {
            calls.add("take " + piece);
        }

        @Override
        public void removeFromLibrary(UUID piece) {
            calls.add("remove " + piece);
        }

        List<String> ons() {
            return calls.stream().filter(s -> s.startsWith("on ")).toList();
        }
    }

    /** 手动拨动的时钟（纳秒）。 */
    static final class FakeClock implements LongSupplier {
        long t = 1_000_000_000L;

        @Override
        public long getAsLong() {
            return t;
        }

        void advanceMillis(long ms) {
            t += ms * 1_000_000L;
        }
    }

    /** 读语言文件（扁平 JSON）。 */
    static Map<String, String> lang(String name) {
        Map<String, String> m = new HashMap<>();
        try {
            String s = Files.readString(LANG_DIR.resolve(name + ".json"), StandardCharsets.UTF_8);
            Matcher mt = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(s);
            while (mt.find()) m.put(mt.group(1), mt.group(2).replace("\\\"", "\""));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return m;
    }

    /**
     * 不画任何东西、只量文字的画布：按 Minecraft 字体估算宽度（中日文 9，其余 6），可再乘一个放大系数；
     * 记录所有 fill/rect 是否出窗口。
     */
    static final class MeasuringCanvas implements ScoreCanvas {
        final Map<String, String> lang;
        final float widen;
        final int winW, winH;
        int outOfWindow;

        MeasuringCanvas(int winW, int winH, float widen) {
            this.lang = lang("zh_cn");
            this.widen = widen;
            this.winW = winW;
            this.winH = winH;
        }

        private void check(float x1, float y1, float x2, float y2) {
            if (Math.min(x1, x2) < -0.01f || Math.min(y1, y2) < -0.01f || Math.max(x1, x2) > winW + 0.01f
                    || Math.max(y1, y2) > winH + 0.01f) outOfWindow++;
        }

        @Override
        public void glyph(Glyph glyph, float x, float y, float staffSpace, int argb) {
        }

        @Override
        public void rect(float x, float y, float w, float h, int argb) {
        }

        @Override
        public void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, int argb) {
        }

        @Override
        public void textScaled(String text, float x, float y, float scale, int argb) {
        }

        @Override
        public void pushClip(int x, int y, int w, int h) {
        }

        @Override
        public void popClip() {
        }

        @Override
        public float pixelScale() {
            return 2f;
        }

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
            check(x1, y1, x2, y2);
        }

        @Override
        public void text(String text, int x, int y, int argb) {
            check(x, y, x + textWidth(text), y + 8);
        }

        @Override
        public int textWidth(String text) {
            int w = 0;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i);
                w += cp >= 0x2E80 ? 9 : 6;
                i += Character.charCount(cp);
            }
            return (int) Math.ceil(w * widen);
        }

        @Override
        public String translate(String key) {
            return lang.getOrDefault(key, key);
        }
    }

    // ------------------------------------------------------------------ 样例乐谱

    static ChordEvent n(int tick, int dur, int... midi) {
        return ChordEvent.of(tick, dur, 100, midi);
    }

    static List<Event> seq(int[][] notes) {
        List<Event> ev = new ArrayList<>();
        int t = 0;
        for (int[] nd : notes) {
            if (nd[1] > 0) ev.add(n(t, nd[0], nd[1]));
            t += nd[0];
        }
        return ev;
    }

    static Score score(String title, int fifths, TimeSigMap ts, int bpm, List<Part> parts) {
        KeySigMap keys = fifths == 0 ? KeySigMap.C_MAJOR : new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
        return new Score(new ScoreMeta(title, "", 3), TempoMap.constant(bpm * 100), ts, keys, parts);
    }

    /** 小星星 8 小节（4/4、C 大调）。 */
    static Score twinkle() {
        int c = 60, d = 62, e = 64, f = 65, g = 67, a = 69;
        int[][] mel = {{Q, c}, {Q, c}, {Q, g}, {Q, g}, {Q, a}, {Q, a}, {H, g}, {Q, f}, {Q, f}, {Q, e}, {Q, e}, {Q, d},
                {Q, d}, {H, c}, {Q, g}, {Q, g}, {Q, f}, {Q, f}, {Q, e}, {Q, e}, {H, d}, {Q, g}, {Q, g}, {Q, f}, {Q, f},
                {Q, e}, {Q, e}, {H, d}};
        Part p = new Part("旋律", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, seq(mel))));
        return score("小星星", 0, TimeSigMap.COMMON, 120, List.of(p));
    }

    /** 三个声部：旋律（高音）、钢琴（两行）、贝斯（低音）。 */
    static Score threeParts() {
        Score tw = twinkle();
        Part melody = tw.parts().get(0);
        List<Event> up = List.of(n(0, H, 72, 76), n(H, H, 72, 77), n(W, W, 71, 74, 79), n(2 * W, H, 72, 76),
                n(2 * W + H, Q, 74), n(2 * W + H + Q, Q, 76));
        List<Event> lo = List.of(n(0, W, 48, 55), n(W, H, 43), n(W + H, H, 47), n(2 * W, W, 48));
        Part piano = new Part("钢琴伴奏", 1, StaffType.GRAND, List.of(new Voice(0, up), new Voice(1, lo)));
        List<Event> bass = List.of(n(0, Q, 36), n(Q, Q, 43), n(H, H, 36), n(W, H, 31), n(W + H, H, 35));
        Part bassPart = new Part("Bass", 7, StaffType.SINGLE_BASS, List.of(new Voice(0, bass)));
        return score("三声部", 0, TimeSigMap.COMMON, 96, List.of(melody, piano, bassPart));
    }

    /** 很长的乐谱（measures 小节的音阶型）。 */
    static Score longScore(int measures) {
        int[] scale = {60, 62, 64, 65, 67, 69, 71, 72, 74, 76, 77, 79};
        List<Event> ev = new ArrayList<>();
        int t = 0;
        for (int m = 0; m < measures; m++) {
            int b = m % 5;
            switch (m % 4) {
                case 0 -> {
                    for (int i = 0; i < 4; i++) ev.add(n(t + i * Q, Q, scale[b + i]));
                }
                case 1 -> {
                    for (int i = 0; i < 8; i++) ev.add(n(t + i * 240, 240, scale[b + (i % 5)]));
                }
                case 2 -> {
                    ev.add(n(t, 720, scale[b + 4]));
                    ev.add(n(t + 720, 240, scale[b + 3]));
                    ev.add(n(t + H, H, scale[b + 2], scale[b + 4]));
                }
                default -> ev.add(n(t, W, scale[b]));
            }
            t += W;
        }
        Part p = new Part("Long", 2, StaffType.SINGLE_TREBLE, List.of(new Voice(0, ev)));
        return score("Long piece", 2, TimeSigMap.COMMON, 132, List.of(p));
    }
}
