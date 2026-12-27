package io.github.ch3225.fifteenkey.core.follow;

import io.github.ch3225.fifteenkey.core.play.LeadIn;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 一份总谱里跟弹需要的东西：所有声部的发声音符（按起音排序）、小节、长度。建好后不变。 */
public final class FollowTrack {
    private static final int MIDI_OFFSET = 21;

    /**
     * 一个要弹的音。
     *
     * @param id       在 {@link #notes()} 里的下标
     * @param key      原 mod 的按键编号（MIDI 音高 − 21）
     * @param barTicks 这个音所在小节的长度：指针转一圈、瀑布流落一趟都是这么长
     * @param offTick  画面上的结束位置：比真正的结束早一点点，同一个键连着的两个音之间才看得出要松手
     */
    public record Note(int id, int part, int key, int startTick, int offTick, double start, double end, int barTicks) {
    }

    private final Score score;
    private final List<Note> notes;
    private final double endSeconds;

    public FollowTrack(Score score) {
        this.score = score;
        List<Note> raw = new ArrayList<>();
        List<Part> parts = score.parts();
        for (int p = 0; p < parts.size(); p++) {
            // 同一声部里同时起音的同一个音（两条旋律线重合）只算一个，取长的
            Map<Long, Note> seen = new HashMap<>();
            for (ScoreTimeline.SoundingNote n : ScoreTimeline.soundingNotes(parts.get(p), score.tempo())) {
                int len = n.endTick() - n.startTick();
                Note note = new Note(0, p, n.midi() - MIDI_OFFSET, n.startTick(),
                        n.endTick() - Math.min(Score.PPQ / 8, len / 4), n.startSec(), n.endSec(),
                        score.timeSigs().changeAtTick(n.startTick()).measureTicks());
                seen.merge((long) n.startTick() << 8 | n.midi(), note, (a, b) -> a.offTick() >= b.offTick() ? a : b);
            }
            raw.addAll(seen.values());
        }
        raw.sort(Comparator.comparingInt(Note::startTick).thenComparingInt(Note::part).thenComparingInt(Note::key));
        List<Note> out = new ArrayList<>(raw.size());
        for (Note n : raw) {
            out.add(new Note(out.size(), n.part(), n.key(), n.startTick(), n.offTick(), n.start(), n.end(), n.barTicks()));
        }
        this.notes = List.copyOf(out);
        this.endSeconds = score.tempo().secondsAt(score.playEndTick());
    }

    public Score score() {
        return score;
    }

    public List<Note> notes() {
        return notes;
    }

    public int partCount() {
        return score.parts().size();
    }

    public boolean hasNotes(int part) {
        return notes.stream().anyMatch(n -> n.part() == part);
    }

    public String partName(int part) {
        return score.parts().get(part).name();
    }

    public int partInstrument(int part) {
        return score.parts().get(part).defaultInstrument();
    }

    /** 进度条的终点（秒）。 */
    public double endSeconds() {
        return endSeconds;
    }

    /** 自己开始放时前面留多长（秒）：两个空小节；有弱起时减去弱起（{@link LeadIn}）。 */
    public double leadSeconds() {
        return LeadIn.seconds(score);
    }

    /** 负的秒数按开头的速度往前推。 */
    public double tickAt(double seconds) {
        return score.tempo().tickAtSeconds(seconds);
    }

    /** 这个位置一小节几拍。 */
    public int beatsAt(double tick) {
        return score.timeSigs().changeAtTick((int) Math.max(0, tick)).num();
    }

    public int barTicksAt(double tick) {
        return score.timeSigs().changeAtTick((int) Math.max(0, tick)).measureTicks();
    }

    /** tick 之后第一个小节线（不早于 0）。 */
    public int barLineAfter(double tick) {
        TimeSigMap ts = score.timeSigs();
        if (tick <= 0) {
            return 0;
        }
        return ts.measureStartTick(ts.measureAt((int) Math.floor(tick)) + 1);
    }

    /** 第一个起音 ≥ seconds 的音的下标。 */
    public int firstFrom(double seconds) {
        int lo = 0;
        int hi = notes.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (notes.get(mid).start() < seconds) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    // =========================================================== 声部的主次

    private List<Integer> prominence;

    /**
     * 有音的声部，从最显眼的到最不显眼的。第一个是主声部（排在最前面的），其余按三样估计：
     * 常换音（一直按着同几个音的铺底不算）、音区高（低音听着像背景）、音不太短（分解和弦听着像花边，长一点的音才像另一条旋律）。
     * 和主声部同时起、同一个音名的不算，那只是在加厚旋律。
     */
    public List<Integer> partsByProminence() {
        if (prominence != null) {
            return prominence;
        }
        Map<Integer, List<Note>> of = new java.util.TreeMap<>();
        for (Note n : notes) {
            of.computeIfAbsent(n.part(), k -> new ArrayList<>()).add(n);
        }
        List<Integer> out = new ArrayList<>(of.keySet());
        if (out.size() > 2) {
            java.util.Set<Long> melody = new java.util.HashSet<>();
            for (Note n : of.get(out.get(0))) {
                melody.add(pitchAt(n));
            }
            Map<Integer, Double> weight = new HashMap<>();
            of.forEach((p, mine) -> weight.put(p, weight(mine, melody)));
            out.subList(1, out.size()).sort(Comparator.comparingDouble((Integer p) -> -weight.get(p)));
        }
        prominence = List.copyOf(out);
        return prominence;
    }

    private static long pitchAt(Note n) {
        return (long) n.startTick() << 4 | Math.floorMod(n.key(), 12);
    }

    private static double weight(List<Note> mine, java.util.Set<Long> melody) {
        int onsets = 0;
        int moves = 0;
        double height = 0;
        double length = 0;
        int before = -1;
        for (int i = 0; i < mine.size(); ) {
            Note top = mine.get(i); // 同时起的几个音取最高的
            int start = top.startTick();
            for (; i < mine.size() && mine.get(i).startTick() == start; i++) {
                top = mine.get(i).key() > top.key() ? mine.get(i) : top;
                length += mine.get(i).offTick() - start;
            }
            onsets++;
            height += top.key();
            moves += top.key() != before && !melody.contains(pitchAt(top)) ? 1 : 0;
            before = top.key();
        }
        double high = Math.max(0.2, Math.min(1, (height / onsets - 20) / 24)); // F2 以下算低音，E4 以上算满
        double beats = Math.min(1, length / mine.size() / Score.PPQ);
        return Math.pow(moves, 0.6) * Math.sqrt((double) moves / onsets) * high * high * Math.sqrt(beats);
    }

    // =========================================================== 谱子的调

    /** 大调音阶的七个音（相对主音的半音数）。 */
    private static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11};
    /** 十二个音在大调、小调里通常出现得多不多（Krumhansl 的调性轮廓），从主音开始排。 */
    private static final double[] MAJOR = {6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88};
    private static final double[] MINOR = {6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17};
    /** 换一次调至少要多弹到这么多个音才值得（免得几个临时升降号就来回换）。 */
    private static final double CHANGE_COST = 10;
    /** 几个调弹得到的音一样多时，每小节给更像的那个这么一点优势（单位：音）。 */
    private static final double LIKENESS = 0.25;
    /** 别的声部弹不到一个音算多少（自己的声部算 1）：只看一条伴奏容易认错整首的调。 */
    private static final double OTHERS = 0.5;
    /** 定八度时，同一时刻一起按下的几个音里最高的算 1 个，下面的（和弦、八度重复）每个算这么多。 */
    private static final double LOWER_VOICE = 1.0 / 3;
    /** 定八度时，十五键够不着的音里，比十五键高的每个再扣这么多：差不多时宁可丢低音，不丢高音。 */
    private static final double TOO_HIGH = 0.25;

    /**
     * 跟着一个声部弹时，十五键该放在哪。
     *
     * @param tonic    谱子的调：1 是哪个音（0 = C … 11 = B）。小调按关系大调算（a 小调 → C），简谱也这么写
     * @param position 第一个键的按键编号；一般就是 tonic 的某个八度（怎么挑见 {@link #place}），乐器音域太窄放不下时不管调
     * @param fromTick 从哪里到哪里是这个调（中间转调的曲子分几段；分界不一定在小节线上，见 {@link #settleBoundaries}）
     */
    public record Home(int tonic, int position, int fromTick, int toTick) {
    }

    private record HomeKey(int part, int low, int high, int playLow, int playHigh) {
    }

    private final Map<HomeKey, List<Home>> homes = new HashMap<>();

    /**
     * 这个声部放到 tick 时，十五键该放在哪；整首都没有音时 null。每帧都可以问（算过的会记住）。
     *
     * @param part    跟的声部；−1（只听）时按第一个有音的声部算
     * @param offsets 15 个键相对第一个键的半音数
     * @param low     第一个键最低能放在哪
     * @param high    第一个键最高能放在哪
     */
    public Home home(int part, double tick, int[] offsets, int low, int high) {
        return home(part, tick, offsets, low, high, 0, Integer.MAX_VALUE);
    }

    /**
     * 同上，十五键可以伸到乐器音域外面时用：[low, high] 里有的位置上，一部分键乐器发不出。
     *
     * @param playLow  乐器发得出的最低的按键编号；发不出的音不算弹得到
     * @param playHigh 最高的
     */
    public Home home(int part, double tick, int[] offsets, int low, int high, int playLow, int playHigh) {
        if (notes.isEmpty()) {
            return null;
        }
        List<Home> list = homes.computeIfAbsent(new HomeKey(part, low, high, playLow, playHigh),
                k -> findHomes(hasNotes(part) ? part : notes.stream().mapToInt(Note::part).min().getAsInt(),
                        offsets, low, high, playLow, playHigh));
        Home at = list.get(0);
        for (Home h : list) {
            if (h.fromTick() <= tick) {
                at = h;
            }
        }
        return at;
    }

    private List<Home> findHomes(int part, int[] offsets, int low, int high, int playLow, int playHigh) {
        List<Note> mine = notes.stream().filter(n -> n.part() == part).toList();
        TimeSigMap ts = score.timeSigs();
        int[] tonics = tonicOfMeasures(part);
        List<Home> out = new ArrayList<>();
        for (int from = 0, m = 1; m <= tonics.length; m++) {
            if (m == tonics.length || tonics[m] != tonics[from]) {
                int a = ts.measureStartTick(from);
                int b = m == tonics.length ? Integer.MAX_VALUE : ts.measureStartTick(m);
                List<Note> here = mine.stream().filter(n -> n.startTick() >= a && n.startTick() < b).toList();
                out.add(new Home(tonics[from], place(here.isEmpty() ? mine : here, tonics[from], offsets, low, high, playLow, playHigh), a, b));
                from = m;
            }
        }
        return settleBoundaries(out, mine, offsets);
    }

    /**
     * 转调的地方不一定正好在小节线上：上一段的最后一个音常落在下一小节的第一拍，下一段也常有弱起。
     * 所以在小节线前后各一小节里挑一个起音当分界，让这附近十五键弹不到的音最少；
     * 不比小节线更好时就用小节线，一样好的几个里取离小节线最近的。
     */
    private List<Home> settleBoundaries(List<Home> homes, List<Note> mine, int[] offsets) {
        List<Home> out = new ArrayList<>(homes);
        for (int i = 0; i + 1 < out.size(); i++) {
            Home a = out.get(i);
            Home b = out.get(i + 1);
            int line = a.toTick();
            int lo = Math.max(a.fromTick(), line - barTicksAt(line - 1));
            int hi = (int) Math.min(b.toTick(), (long) line + barTicksAt(line));
            List<Note> near = mine.stream().filter(n -> n.startTick() >= lo && n.startTick() < hi).toList();
            int best = line;
            int fewest = misses(near, line, a.position(), b.position(), offsets);
            for (Note n : near) {
                int at = n.startTick();
                if (at <= a.fromTick()) {
                    continue; // 上一段不能一个音都不剩
                }
                int missed = misses(near, at, a.position(), b.position(), offsets);
                if (missed < fewest || missed == fewest && Math.abs(at - line) < Math.abs(best - line)) {
                    best = at;
                    fewest = missed;
                }
            }
            out.set(i, new Home(a.tonic(), a.position(), a.fromTick(), best));
            out.set(i + 1, new Home(b.tonic(), b.position(), best, b.toTick()));
        }
        return out;
    }

    /** 分界放在 at 时，near 里有几个音不在自己那一段的十五个键上（at 之前的按 before 的位置算，之后的按 after）。 */
    private static int misses(List<Note> near, int at, int before, int after, int[] offsets) {
        int count = 0;
        for (Note n : near) {
            if (Arrays.binarySearch(offsets, n.key() - (n.startTick() < at ? before : after)) < 0) {
                count++;
            }
        }
        return count;
    }

    /**
     * 每小节是什么调（1 是哪个音）。弹不到的音越少越好（主要看跟的声部，也参考别的声部），换调有代价，
     * 用动态规划求总代价最小的安排；弹得到的音一样多的几个调里，写明的调号优先，其次是和全曲的音高分布最像的。
     */
    private int[] tonicOfMeasures(int part) {
        TimeSigMap ts = score.timeSigs();
        int measures = ts.measureAt(notes.get(notes.size() - 1).startTick()) + 1;
        double[][] cost = new double[measures][12];
        double[] weight = new double[12];
        for (Note n : notes) {
            weight[Math.floorMod(n.key() + MIDI_OFFSET, 12)] += Math.min(n.offTick() - n.startTick(), n.barTicks());
        }
        for (Note n : notes) {
            double[] c = cost[ts.measureAt(n.startTick())];
            for (int t = 0; t < 12; t++) {
                if (Arrays.binarySearch(SCALE, Math.floorMod(n.key() + MIDI_OFFSET - t, 12)) < 0) {
                    c[t] += n.part() == part ? 1 : OTHERS;
                }
            }
        }
        for (int m = 0; m < measures; m++) {
            int fifths = score.keySigs().fifthsAt(ts.measureStartTick(m));
            for (int t = 0; t < 12; t++) {
                boolean written = fifths != 0 && t == Math.floorMod(fifths * 7, 12); // 没有升降号多半只是没填
                double like = written ? 1 : Math.max(correlation(weight, MAJOR, t), correlation(weight, MINOR, t + 9));
                cost[m][t] += LIKENESS * (1 - like);
            }
        }
        int[][] came = new int[measures][12];
        for (int m = 1; m < measures; m++) {
            int cheapest = 0;
            for (int t = 1; t < 12; t++) {
                cheapest = cost[m - 1][t] < cost[m - 1][cheapest] ? t : cheapest;
            }
            for (int t = 0; t < 12; t++) {
                boolean change = cost[m - 1][cheapest] + CHANGE_COST < cost[m - 1][t];
                came[m][t] = change ? cheapest : t;
                cost[m][t] += change ? cost[m - 1][cheapest] + CHANGE_COST : cost[m - 1][t];
            }
        }
        int[] out = new int[measures];
        for (int t = 1; t < 12; t++) {
            out[measures - 1] = cost[measures - 1][t] < cost[measures - 1][out[measures - 1]] ? t : out[measures - 1];
        }
        for (int m = measures - 1; m > 0; m--) {
            out[m - 1] = came[m][out[m]];
        }
        return out;
    }

    /**
     * 调定了之后放在哪个八度（决策 #70）。给每个位置打分，取分最高的：
     * <ul>
     * <li>弹得到的音加分：同一时刻一起按下的几个音里，最高的那个算 1，下面的每个算 {@link #LOWER_VOICE}——
     * 下面的多半是和弦、八度重复，要先保住最上面那条线；</li>
     * <li>够不着的音里，比十五键高的每个再扣 {@link #TOO_HIGH}（照上面的分量）：两个位置差不多时取高的那个，
     * 宁可丢低音，不丢高音；</li>
     * <li>乐器发不出的音不算（[low, high] 可以伸到音域外面，见 {@link #home(int, double, int[], int, int, int, int)}）。</li>
     * </ul>
     * 分数一样时取伸出音域少的，再一样取让这些音尽量居中的。音域太窄、这个调放不下时不管调。
     */
    private static int place(List<Note> here, int tonic, int[] offsets, int low, int high, int playLow, int playHigh) {
        Map<Integer, Integer> top = new HashMap<>();
        for (Note n : here) {
            top.merge(n.startTick(), n.key(), Math::max);
        }
        double[] weight = new double[256];
        double middle = 0;
        double total = 0;
        for (Note n : here) {
            if (n.key() < 0 || n.key() >= weight.length || n.key() < playLow || n.key() > playHigh) {
                continue;
            }
            double w = top.get(n.startTick()) == n.key() ? 1 : LOWER_VOICE;
            weight[n.key()] += w;
            middle += w * n.key();
            total += w;
        }
        middle = total > 0 ? middle / total : 0;
        int span = offsets[offsets.length - 1];
        int best = -1;
        double bestScore = 0;
        int bestOutside = 0;
        for (int pass = 0; pass < 2 && best < 0; pass++) {
            for (int q = low; q <= high; q++) {
                if (pass == 0 && Math.floorMod(q + MIDI_OFFSET, 12) != tonic) {
                    continue;
                }
                double score = 0;
                int outside = 0;
                for (int o : offsets) {
                    int k = q + o;
                    if (k < playLow || k > playHigh) {
                        outside++;
                    } else if (k >= 0 && k < weight.length) {
                        score += weight[k];
                    }
                }
                for (int k = Math.max(0, q + span + 1); k < weight.length; k++) { // 太高的：只数这个位置的音阶上的
                    if (weight[k] > 0 && Arrays.binarySearch(offsets, Math.floorMod(k - q, 12)) >= 0) {
                        score -= TOO_HIGH * weight[k];
                    }
                }
                boolean better = best < 0 || score > bestScore + 1e-9;
                if (!better && score > bestScore - 1e-9) {
                    better = outside < bestOutside || outside == bestOutside
                            && Math.abs(q + span / 2.0 - middle) < Math.abs(best + span / 2.0 - middle);
                }
                if (better) {
                    best = q;
                    bestScore = score;
                    bestOutside = outside;
                }
            }
        }
        return best;
    }

    /** 音高分布和"以 tonic 为主音的调性轮廓"有多像（相关系数）。 */
    private static double correlation(double[] weight, double[] profile, int tonic) {
        double mw = 0;
        double mp = 0;
        for (int i = 0; i < 12; i++) {
            mw += weight[i] / 12;
            mp += profile[i] / 12;
        }
        double wp = 0;
        double ww = 0;
        double pp = 0;
        for (int i = 0; i < 12; i++) {
            double a = weight[(i + tonic) % 12] - mw;
            double b = profile[i] - mp;
            wp += a * b;
            ww += a * a;
            pp += b * b;
        }
        return ww <= 0 ? 0 : wp / Math.sqrt(ww * pp);
    }
}
