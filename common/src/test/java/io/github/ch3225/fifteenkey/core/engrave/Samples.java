package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;

import java.util.ArrayList;
import java.util.List;

/** 测试与离线渲染用的样例乐谱。 */
final class Samples {
    static final int W = 1920, H = 960, DH = 1440, Q = 480, DQ = 720, E = 240, DE = 360, X = 120, T = 60;

    private Samples() {
    }

    /** 顺序写一条旋律线。 */
    static final class V {
        final int staff;
        int t;
        final List<Event> ev = new ArrayList<>();

        V(int staff) {
            this.staff = staff;
        }

        V n(int dur, int... midi) {
            ev.add(ChordEvent.of(t, dur, 100, midi));
            t += dur;
            return this;
        }

        V r(int dur) {
            t += dur;
            return this;
        }

        /** 上一个音的所有音高加延音线。 */
        V tie() {
            ChordEvent c = (ChordEvent) ev.remove(ev.size() - 1);
            List<NotePitch> ps = new ArrayList<>();
            for (NotePitch p : c.pitches()) ps.add(p.withTie(true));
            ev.add(new ChordEvent(c.tick(), c.duration(), ps, c.velocity(), c.tuplet(), c.notated()));
            return this;
        }

        /** 连音中的一个音：dur 为实际时长。 */
        V tup(int dur, int actual, int normal, int group, int type, int... midi) {
            List<NotePitch> ps = new ArrayList<>();
            for (int m : midi) ps.add(NotePitch.of(m));
            ev.add(new ChordEvent(t, dur, ps, 100, new Tuplet(actual, normal, group), new NotatedValue(type, 0)));
            t += dur;
            return this;
        }

        Voice build() {
            return new Voice(staff, ev);
        }
    }

    static Score score(TimeSigMap ts, int fifths, StaffType type, V... voices) {
        List<Voice> vs = new ArrayList<>();
        for (V v : voices) vs.add(v.build());
        KeySigMap keys = fifths == 0 ? KeySigMap.C_MAJOR : new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
        return new Score(new ScoreMeta("sample", "", 0), TempoMap.constant(12000), ts, keys,
                List.of(new Part("p", 0, type, vs)));
    }

    static TimeSigMap meter(int num, int den) {
        return new TimeSigMap(List.of(new TimeSigMap.Change(0, num, den)));
    }

    static NotatedPart notate(Score s, int minMeasures) {
        return Notator.notate(s, 0, minMeasures);
    }

    // ------------------------------------------------------------------ 样例

    static Score twinkle() {
        V v = new V(0);
        int c = 60, d = 62, e = 64, f = 65, g = 67, a = 69;
        v.n(Q, c).n(Q, c).n(Q, g).n(Q, g).n(Q, a).n(Q, a).n(H, g);
        v.n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(Q, d).n(Q, d).n(H, c);
        v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
        v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }

    static Score features() {
        V v = new V(0);
        // m1：附点四分 + 八分，四个连杠八分
        v.n(DQ, 72).n(E, 74).n(E, 76).n(E, 77).n(E, 79).n(E, 76);
        // m2：四个十六分、四分休止、八分休止、♯F 八分、四分 G 连到下一小节
        v.n(X, 67).n(X, 69).n(X, 71).n(X, 72).r(Q).r(E).n(E, 78).n(Q, 79).tie();
        // m3：全音符
        v.n(W, 79);
        // m4：附点八分 + 十六分，八个三十二分，二分
        v.n(DE, 72).n(X, 71).n(T, 72).n(T, 74).n(T, 76).n(T, 77).n(T, 79).n(T, 77).n(T, 76).n(T, 74).n(H, 72);
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }

    static Score grand() {
        V up = new V(0);
        up.n(Q, 76).n(E, 77).n(E, 79).n(Q, 81).n(Q, 79);
        up.n(DQ, 77).n(E, 76).n(H, 74);
        up.n(E, 72).n(E, 74).n(E, 76).n(E, 77).n(Q, 79).n(Q, 84);
        up.n(W, 72, 76, 79);
        V lo = new V(1);
        lo.n(H, 48).n(H, 43);
        lo.n(Q, 50).n(Q, 53).n(Q, 55).n(Q, 47);
        lo.n(H, 48, 55).n(DQ, 45).n(E, 47);
        lo.n(W, 36, 43);
        return score(meter(4, 4), 0, StaffType.GRAND, up, lo);
    }

    static Score chords() {
        V v = new V(0);
        v.n(Q, 60, 64, 67).n(Q, 60, 62, 64).n(Q, 66, 70, 73).n(Q, 67, 71, 74, 77);
        v.n(H, 71, 72).n(H, 75, 78, 82);
        v.n(W, 64, 65, 69);
        v.n(Q, 73, 75).n(Q, 61, 63, 66).n(H, 77, 79, 81, 83);
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }

    /** A 大调：G 还原、C 还原等。 */
    static Score keySharps() {
        V v = new V(0);
        v.n(Q, 69).n(Q, 73).n(Q, 76).n(Q, 67);
        v.n(Q, 72).n(Q, 73).n(Q, 78).n(Q, 77);
        v.n(H, 81).n(H, 69);
        return score(meter(4, 4), 3, StaffType.SINGLE_TREBLE, v);
    }

    /** A♭ 大调（低音谱表）：D 还原、A 还原。 */
    static Score keyFlats() {
        V v = new V(0);
        v.n(Q, 44).n(Q, 48).n(Q, 51).n(Q, 50);
        v.n(Q, 45).n(Q, 44).n(Q, 49).n(Q, 52);
        v.n(H, 56).n(H, 44);
        return score(meter(4, 4), -4, StaffType.SINGLE_BASS, v);
    }

    static Score meters() {
        TimeSigMap ts = new TimeSigMap(List.of(new TimeSigMap.Change(0, 6, 8), new TimeSigMap.Change(2, 3, 4)));
        V v = new V(0);
        v.n(E, 72).n(E, 74).n(E, 76).n(E, 77).n(E, 76).n(E, 74);
        v.n(DQ, 72).n(Q, 67).n(E, 69);
        v.n(Q, 71).n(Q, 72).n(Q, 74);
        v.n(E, 76).n(E, 74).n(E, 72).n(E, 71).n(Q, 72);
        v.n(DH, 72);
        return score(ts, 0, StaffType.SINGLE_TREBLE, v);
    }

    static Score extremes() {
        V up = new V(0);
        up.n(Q, 84).n(Q, 88).n(Q, 91).n(Q, 96);
        up.n(E, 93).n(E, 91).n(E, 89).n(E, 86).n(H, 98);
        up.n(Q, 57).n(Q, 53).n(Q, 50).n(Q, 55);
        up.n(E, 52).n(E, 55).n(E, 57).n(E, 53).n(H, 48);
        V lo = new V(1);
        lo.n(Q, 64).n(Q, 67).n(Q, 72).n(Q, 76);
        lo.n(E, 74).n(E, 71).n(E, 67).n(E, 64).n(H, 69);
        lo.n(Q, 36).n(Q, 33).n(Q, 31).n(Q, 28);
        lo.n(E, 29).n(E, 31).n(E, 33).n(E, 35).n(H, 24);
        return score(meter(4, 4), 0, StaffType.GRAND, up, lo);
    }

    static Score longNote() {
        // 前 4 小节四分音符，第 5 小节第 2 拍起一个长 3 小节减一拍的 G4（跨行），再 F5 和弦跨小节线
        V v = new V(0);
        for (int i = 0; i < 4; i++) v.n(Q, 60 + 2 * i).n(Q, 64 + 2 * i).n(Q, 67).n(Q, 72);
        v.n(Q, 72).n(3 * W - Q, 67).n(Q, 69).n(H, 71).n(Q, 74, 77).tie().n(H, 74, 77).n(H, 72);
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }

    static Score legacy() {
        // 编造的原版乐谱：bps 8，2 格 = 一个四分音符的旋律 + 和弦
        List<SheetNote> notes = new ArrayList<>();
        int[] mel = {67, 67, 69, 71, 72, 71, 69, 67, 65, 64, 62, 64, 67, 0, 60, 0};
        int[] len = {2, 1, 1, 2, 2, 1, 1, 2, 2, 1, 1, 2, 4, 0, 4, 0};
        int t = 0;
        for (int i = 0; i < mel.length; i++) {
            if (mel[i] == 0) continue;
            notes.add(new SheetNote(mel[i], t, len[i], 100));
            t += len[i];
        }
        notes.add(new SheetNote(48, 0, 8, 90));
        notes.add(new SheetNote(55, 0, 8, 90));
        notes.add(new SheetNote(53, 8, 8, 90));
        notes.add(new SheetNote(43, 16, 8, 90));
        notes.add(new SheetNote(36, 24, 8, 90));
        SheetData sd = new SheetData(notes, 8, 8);
        return LegacyConverter.convert(List.of(new LegacyConverter.LegacySheet(sd, 0, "Legacy"))).score();
    }

    static Score many(int measures) {
        V v = new V(0);
        int[] scale = {60, 62, 64, 65, 67, 69, 71, 72, 74, 76, 77, 79};
        long seed = 12345;
        for (int m = 0; m < measures; m++) {
            int pattern = m % 6;
            int base = (int) ((seed = seed * 6364136223846793005L + 1442695040888963407L) >>> 60) % 6;
            switch (pattern) {
                case 0 -> v.n(Q, scale[base]).n(Q, scale[base + 2]).n(Q, scale[base + 4]).n(Q, scale[base + 2]);
                case 1 -> v.n(E, scale[base]).n(E, scale[base + 1]).n(E, scale[base + 2]).n(E, scale[base + 3])
                        .n(H, scale[base + 4]);
                case 2 -> v.n(DQ, scale[base + 3]).n(E, scale[base + 2]).n(H, scale[base]);
                case 3 -> v.n(Q, scale[base + 1]).r(Q).n(Q, scale[base + 3], scale[base + 5]).n(Q, scale[base + 1]);
                case 4 -> v.n(X, scale[base]).n(X, scale[base + 1]).n(X, scale[base + 2]).n(X, scale[base + 3])
                        .n(Q, scale[base + 4]).n(H, scale[base + 5]);
                default -> v.n(W, scale[base + 2]);
            }
        }
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }

    static Score empty() {
        return new Score(new ScoreMeta("empty", "", 0), TempoMap.constant(12000), meter(4, 4), KeySigMap.C_MAJOR,
                List.of(new Part("p", 0, StaffType.SINGLE_TREBLE, List.of())));
    }

    /** 三连音样例（附加）。 */
    static Score tuplets() {
        V v = new V(0);
        v.tup(160, 3, 2, 0, NotatedValue.EIGHTH, 72).tup(160, 3, 2, 0, NotatedValue.EIGHTH, 74)
                .tup(160, 3, 2, 0, NotatedValue.EIGHTH, 76);
        v.n(Q, 77);
        v.tup(320, 3, 2, 1, NotatedValue.QUARTER, 79).tup(320, 3, 2, 1, NotatedValue.QUARTER, 77)
                .tup(320, 3, 2, 1, NotatedValue.QUARTER, 76);
        return score(meter(4, 4), 0, StaffType.SINGLE_TREBLE, v);
    }
}
