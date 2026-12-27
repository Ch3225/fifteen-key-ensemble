package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.editor.EditorDefaults;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 自检用的内置样例乐谱（思路同 common 测试里的 Samples，但不依赖测试类）。
 * <ul>
 *   <li>{@code twinkle}：小星星，8 小节，一个高音谱表声部</li>
 *   <li>{@code grand}：一个大谱表声部（两行谱表）+ 一个高音谱表声部 + 一个低音谱表声部</li>
 *   <li>{@code blank}：空白总谱打开时的乐谱（{@link EditorDefaults#blankScore()}）</li>
 * </ul>
 */
final class SampleScores {
    private static final int W = 1920, H = 960, Q = 480, DQ = 720, E = 240;

    private SampleScores() {
    }

    /** 按名字取样例；不认识的名字抛 IllegalArgumentException。 */
    static Score get(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "twinkle" -> twinkle();
            case "grand" -> grand();
            case "blank" -> EditorDefaults.blankScore();
            case "long" -> longScore();
            case "duet" -> duet();
            default -> throw new IllegalArgumentException("Unknown sample score: " + name + " (twinkle, grand, blank, long, duet)");
        };
    }

    /**
     * 播放自检用的两声部样例（120 bpm，32 秒）：声部 0 = 小星星旋律（四分音符为主，C4–A4）重复 2 遍，
     * 声部 1 = 每小节两个二分音符的低音（C3–G3）。默认乐器钢琴 14 / 大提琴 10（播放时由命令指定）。
     */
    static Score duet() {
        V mel = new V(0);
        for (int i = 0; i < 2; i++) {
            V t = twinkleMelody();
            for (Event e : t.ev) {
                ChordEvent c = (ChordEvent) e;
                mel.n(c.duration(), c.pitches().get(0).midi());
            }
        }
        V bass = new V(0);
        int[] roots = {48, 53, 48, 55, 53, 48, 55, 48};
        for (int i = 0; i < 16; i++) {
            int r = roots[i % roots.length];
            bass.n(H, r).n(H, r + 7 > 55 ? r - 5 : r + 7);
        }
        return score("Duet sample",
                new Part("Melody", 14, StaffType.SINGLE_TREBLE, List.of(mel.build())),
                new Part("Bass", 10, StaffType.SINGLE_BASS, List.of(bass.build())));
    }

    /** 长谱（测滚动）：小星星旋律重复 5 遍 = 40 小节，一个高音谱表声部（钢琴）。 */
    static Score longScore() {
        V v = new V(0);
        int c = 60, d = 62, e = 64, f = 65, g = 67, a = 69;
        for (int i = 0; i < 5; i++) {
            v.n(Q, c).n(Q, c).n(Q, g).n(Q, g).n(Q, a).n(Q, a).n(H, g);
            v.n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(Q, d).n(Q, d).n(H, c);
            v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
            v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
        }
        return score("Long sample", new Part("Melody", 14, StaffType.SINGLE_TREBLE, List.of(v.build())));
    }

    /** 顺序写一条旋律线。 */
    private static final class V {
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

        Voice build() {
            return new Voice(staff, ev);
        }
    }

    private static Score score(String title, Part... parts) {
        return new Score(new ScoreMeta(title, "", 0), TempoMap.constant(TempoMap.DEFAULT_BPM100), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, List.of(parts));
    }

    private static V twinkleMelody() {
        V v = new V(0);
        int c = 60, d = 62, e = 64, f = 65, g = 67, a = 69;
        v.n(Q, c).n(Q, c).n(Q, g).n(Q, g).n(Q, a).n(Q, a).n(H, g);
        v.n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(Q, d).n(Q, d).n(H, c);
        v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
        v.n(Q, g).n(Q, g).n(Q, f).n(Q, f).n(Q, e).n(Q, e).n(H, d);
        return v;
    }

    static Score twinkle() {
        // 乐器 14 = 钢琴
        return score("Twinkle", new Part("Melody", 14, StaffType.SINGLE_TREBLE, List.of(twinkleMelody().build())));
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
        V bass = new V(0);
        bass.n(W, 36).n(W, 41).n(W, 43).n(W, 36);
        // 乐器 14 = 钢琴、9 = 小提琴、10 = 大提琴
        return score("Grand sample",
                new Part("Piano", 14, StaffType.GRAND, List.of(up.build(), lo.build())),
                new Part("Violin", 9, StaffType.SINGLE_TREBLE, List.of(twinkleMelody().build())),
                new Part("Cello", 10, StaffType.SINGLE_BASS, List.of(bass.build())));
    }
}
