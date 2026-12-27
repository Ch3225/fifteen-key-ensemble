package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 把一个声部的音分成两层（决策 #52）：上面一层是主旋律和它附近的音，下面一层是低音区的和声、低音。
 * 一行改成两行、原版乐谱转成总谱的声部，都用它来决定哪些音写在下面一行。
 *
 * <p>不按音高逐个音切。先看有没有两层的证据（两个音离得比一只手够得着的远，而且是一起按下的，或者一个按着不放、
 * 另一条线在走；再就是低音和和弦轮流出现），没有就不分。有证据时找一条随时间慢慢移动的分界线：同时响着的音之间
 * 有大空隙的地方，线从空隙里穿过；只有一层在响的时候，线离这些音远一点，尽量不动，并让每一层自己的音高连贯。
 * 用动态规划找整首曲子代价小的一条线（“连贯”那一项跟线走过的路有关，每个位置只留最便宜的一种走法，所以是近似的最小）。
 * 分出来的下面一层整体上不在低音区，或者和上面一层离得不够远，就认为只有一层，不分。</p>
 *
 * <p>所以：单独一条旋律（再低、跳得再远、音与音之间连奏时盖住一点也是）、让它一直响的分解和弦、
 * 一只手的和弦和八度叠音、平行三度和六度的两条线，都是一层，不分；
 * 旋律加低音、右手加左手、低音单音和和弦轮流出现的伴奏，分成两层。分界线是随时间移动的，
 * 所以旋律某处比低音那一层在别处的音还低，也留在上面一层。</p>
 *
 * <p>分不准的地方：两层在同一时刻挤到一起甚至交叉时（右手的音正好等于左手和弦的最高音），那几个音可能归错层。</p>
 */
public final class StaffSplitter {
    private StaffSplitter() {
    }

    /** 一个发声的音：起点、终点（tick）和音高（MIDI 编号）。延音线连起来的几个音算一个。 */
    public record Note(int tick, int end, int midi) {
    }

    // ---- 有没有两层的证据
    /**
     * 一只手够得着的最大距离（一个八度）。两个音离得比这还远，才可能是两层：一起按下的两个音之间超过这么远，
     * 或者一个音按着不放、离它超过这么远的地方另一条线接连走了至少两个音。
     * 不算证据的：前一个音拖长一点盖住后一个音（连奏的一条旋律）；一串音都留着不松开（让它一直响的分解和弦）；
     * 八度以内的任何组合（一只手的和弦、八度叠音，其中一个音用延音线拖长也一样）。
     */
    private static final int ONE_HAND = 12;
    /** “接连走”：前一个音结束了下一个音才起音；连奏时可以盖住一点，最多是两个音里短的那个的这么多分之一。 */
    private static final int LEGATO_PART = 4;
    /** 低音和和弦轮流出现时，和弦最低的音至少比低音高这么多（纯五度）。 */
    private static final int LAYER_GAP = 7;

    // ---- 分界线的代价（单位：半音）
    /** 线从同时响着的两个音之间穿过时，空隙越大越好，到一个八度为止。 */
    private static final int GAP_CAP = 12;
    /** 空隙的头两个半音不算好处：和弦里挨着的二度不该吸引这条线。 */
    private static final int GAP_FREE = 2;
    /** 一起按下、一起松开、相距不超过 {@link #ONE_HAND} 的几个音是一只手弹的一个和弦（八度叠音也是）：线从中间穿过去要付这么多代价。 */
    private static final double SPLIT_ONE_HAND = 1;
    /**
     * 低音和和弦轮流出现（“嘭—嚓”）也是两层的证据，虽然它们不同时响：一个低的单音，接着一个整个比它高出至少
     * {@link #LAYER_GAP} 的和弦，再回到差不多那么低的单音。回来的单音和第一个相差不超过这么多才算；全曲至少出现这么多次。
     */
    private static final int SAME_REGISTER = 5;
    private static final int TURNS_NEEDED = 2;
    /** 线每移动一个半音的代价：线不能跟着每个音跳。 */
    private static final double MOVE = 1;
    /** 只有一层在响时，线离最近的音不到这么远就罚，免得线贴着音走。 */
    private static final int MARGIN = 4;
    private static final double MARGIN_WEIGHT = 0.5;
    /** 只有一层在响时，把这些音算作下面一层的额外代价：拿不准的音算上面一层。 */
    private static final double ALL_LOWER = 2;
    /** 每一层自己的音高要连贯：这一组音和这一层上一组音的平均音高每差一个半音的代价。 */
    private static final double CONTINUITY = 0.3;
    /** 一层停了一个全音符再接上，相当于音高差了这么多；连同音高差最多算一个八度。 */
    private static final double PAUSE_PER_WHOLE = 3;
    private static final double CONTINUITY_CAP = 12;
    /** 一层的第一组音没有可比的，按差这么多算。 */
    private static final double FIRST_GROUP = 6;
    /** 线每偏离两层正中一个半音的代价：很小，别的都一样时才起作用。 */
    private static final double CENTER_PULL = 0.1;
    /** 正中的位置要靠分层的结果来定，分层又用到它，所以来回算几遍。 */
    private static final int ROUNDS = 3;

    // ---- 分出来以后，算不算两层
    /** 下面一层的中位音高不高于它（D4），才算在低音区。 */
    private static final int LOWER_MEDIAN_MAX = 62;
    /** 上面一层的中位音高不低于它（降 B3）：两层都很低的，是一条低音线，不分。 */
    private static final int UPPER_MEDIAN_MIN = 58;
    /** 两层的中位音高至少隔一个八度：平行三度、六度的两条线是一层。 */
    private static final int LAYERS_APART = 12;

    /** 分界线可以在的位置：音高 &lt; 位置的音在下面一层，所以 0 = 全在上面，128 = 全在下面。 */
    private static final int CUTS = 129;

    /**
     * 这些音分成两层时，哪些在下面一层。
     *
     * @return 和 notes 一一对应，true = 下面一层；只有一层（不该分）时返回 null
     */
    public static boolean[] lowerLayer(List<Note> notes) {
        for (Note note : notes) {
            if (note.midi() < 0 || note.midi() > 127) {
                return null; // 不是能记在谱上的音高：不分，原样留着
            }
        }
        List<List<Integer>> groups = groupByOnset(notes);
        double center = centerOfGaps(notes, groups);
        if (Double.isNaN(center)) {
            return null; // 没有两层的证据
        }
        boolean[] lower = null;
        for (int round = 0; round < ROUNDS; round++) {
            lower = cheapestLine(notes, groups, center);
            double up = median(notes, lower, false);
            double down = median(notes, lower, true);
            if (Double.isNaN(up) || Double.isNaN(down)) {
                return null; // 线把所有音都放到了一边
            }
            center = (up + down) / 2;
        }
        double up = median(notes, lower, false);
        double down = median(notes, lower, true);
        if (down > LOWER_MEDIAN_MAX || up < UPPER_MEDIAN_MIN || up - down < LAYERS_APART) {
            return null;
        }
        return lower;
    }

    /** 同一时刻起音的音一组，按时间排；组里是 notes 的下标。 */
    private static List<List<Integer>> groupByOnset(List<Note> notes) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt((Integer i) -> notes.get(i).tick()).thenComparingInt(i -> notes.get(i).midi()));
        List<List<Integer>> groups = new ArrayList<>();
        for (int i : order) {
            if (groups.isEmpty() || notes.get(groups.get(groups.size() - 1).get(0)).tick() != notes.get(i).tick()) {
                groups.add(new ArrayList<>());
            }
            groups.get(groups.size() - 1).add(i);
        }
        return groups;
    }

    /**
     * 有没有两层的证据，分界线大致该在哪：证据（见 {@link #ONE_HAND}）所在的空隙的中点，取中位数。
     * 没有同时响的证据时看低音和和弦是不是轮流出现。都没有时返回 NaN。
     */
    private static double centerOfGaps(List<Note> notes, List<List<Integer>> groups) {
        List<Double> middles = new ArrayList<>();
        // 一起按下的音（组里按音高从低到高排）：相邻两个之间超过一只手
        for (List<Integer> group : groups) {
            int widest = ONE_HAND;
            double middle = Double.NaN;
            for (int i = 0; i + 1 < group.size(); i++) {
                int low = notes.get(group.get(i)).midi();
                int high = notes.get(group.get(i + 1)).midi();
                if (high - low > widest) {
                    widest = high - low;
                    middle = (low + high) / 2.0;
                }
            }
            if (!Double.isNaN(middle)) {
                middles.add(middle);
            }
        }
        heldAgainstMoving(notes, groups, middles);
        if (middles.isEmpty()) {
            middles = turnsOfBassAndChord(notes, groups);
        }
        if (middles.isEmpty()) {
            return Double.NaN;
        }
        Collections.sort(middles);
        int n = middles.size();
        return (middles.get((n - 1) / 2) + middles.get(n / 2)) / 2;
    }

    /**
     * 一个音按着不放的时候，离它超过一只手的地方（都在它上面，或者都在它下面）另一条线接连走了至少两个音：
     * 第一个音整个落在长音里面，它走完了（连奏时可以还剩一点，见 {@link #LEGATO_PART}）第二个音才起音，
     * 第二个音起音时长音还按着。一串音都留着不松开、后面的音叠上来的，不是“接连走”。
     * 每个这样的长音往 middles 里记一处（长音和第二个音的中点）。
     */
    private static void heldAgainstMoving(List<Note> notes, List<List<Integer>> groups, List<Double> middles) {
        for (int g = 0; g < groups.size(); g++) {
            for (int x : groups.get(g)) {
                Note held = notes.get(x);
                // 长音上面（[0]）、下面（[1]）那条线里最早走完的那个音：什么时候结束、有多长；还没有 = MAX
                int[] firstEnd = {Integer.MAX_VALUE, Integer.MAX_VALUE};
                int[] firstLength = new int[2];
                boolean found = false;
                for (int h = g; h < groups.size() && !found; h++) {
                    List<Integer> group = groups.get(h);
                    if (notes.get(group.get(0)).tick() >= held.end()) {
                        break;
                    }
                    for (int i : group) {
                        Note other = notes.get(i);
                        if (i == x || Math.abs(other.midi() - held.midi()) <= ONE_HAND) {
                            continue;
                        }
                        int side = other.midi() > held.midi() ? 0 : 1;
                        if (firstEnd[side] == Integer.MAX_VALUE) {
                            continue;
                        }
                        int overlap = Math.min(firstLength[side], other.end() - other.tick()) / LEGATO_PART;
                        if (other.tick() >= firstEnd[side] - overlap) {
                            middles.add((held.midi() + other.midi()) / 2.0);
                            found = true;
                            break;
                        }
                    }
                    for (int i : group) {
                        Note other = notes.get(i);
                        if (i == x || Math.abs(other.midi() - held.midi()) <= ONE_HAND || other.end() > held.end()) {
                            continue;
                        }
                        int side = other.midi() > held.midi() ? 0 : 1;
                        if (other.end() < firstEnd[side]) {
                            firstEnd[side] = other.end();
                            firstLength[side] = other.end() - other.tick();
                        }
                    }
                }
            }
        }
    }

    /**
     * “低的单音 — 比它高的和弦 — 回到低的单音”出现的地方，单音和和弦之间空隙的中点；出现得不够多时返回空表。
     */
    private static List<Double> turnsOfBassAndChord(List<Note> notes, List<List<Integer>> groups) {
        List<Double> middles = new ArrayList<>();
        for (int g = 0; g + 2 < groups.size(); g++) {
            List<Integer> bass = groups.get(g);
            List<Integer> chord = groups.get(g + 1);
            List<Integer> back = groups.get(g + 2);
            if (bass.size() != 1 || back.size() != 1 || chord.size() < 2) {
                continue;
            }
            int low = notes.get(bass.get(0)).midi();
            int bottom = notes.get(chord.get(0)).midi(); // 组里按音高从低到高排
            int again = notes.get(back.get(0)).midi();
            if (bottom - low >= LAYER_GAP && bottom - again >= LAYER_GAP && Math.abs(again - low) <= SAME_REGISTER) {
                middles.add((low + bottom) / 2.0);
            }
        }
        return middles.size() >= TURNS_NEEDED ? middles : new ArrayList<>();
    }

    /** 代价小的分界线（近似最小，见类说明）：每个起音时刻一个位置。返回每个音在不在线下面。 */
    private static boolean[] cheapestLine(List<Note> notes, List<List<Integer>> groups, double center) {
        int count = groups.size();
        double[] cost = new double[CUTS];
        byte[][] cameFrom = new byte[count][CUTS];
        // 走到每个位置的那条线上，上面一层（[0]）、下面一层（[1]）最近一组音的平均音高和时刻；还没有音时音高是 -1
        double[][] lastPitch = new double[2][CUTS];
        int[][] lastTick = new int[2][CUTS];
        for (double[] row : lastPitch) {
            Arrays.fill(row, -1);
        }
        List<Integer> sounding = new ArrayList<>();
        for (int g = 0; g < count; g++) {
            List<Integer> group = groups.get(g);
            int now = notes.get(group.get(0)).tick();
            sounding.removeIf(i -> notes.get(i).end() <= now);
            sounding.addAll(group);

            // 线从上一个时刻的哪个位置移过来最便宜
            double[] reach = cost.clone();
            int[] from = new int[CUTS];
            for (int k = 0; k < CUTS; k++) {
                from[k] = k;
            }
            if (g > 0) {
                for (int k = 1; k < CUTS; k++) {
                    if (reach[k - 1] + MOVE < reach[k]) {
                        reach[k] = reach[k - 1] + MOVE;
                        from[k] = from[k - 1];
                    }
                }
                for (int k = CUTS - 2; k >= 0; k--) {
                    if (reach[k + 1] + MOVE < reach[k]) {
                        reach[k] = reach[k + 1] + MOVE;
                        from[k] = from[k + 1];
                    }
                }
            }

            // 每个位置上、下最近的正在响的音
            int[] above = new int[CUTS]; // 音高 >= k 的最低的音，没有 = -1
            int[] below = new int[CUTS]; // 音高 < k 的最高的音，没有 = -1
            int[] at = soundingByPitch(notes, sounding);
            above[CUTS - 1] = -1;
            for (int k = CUTS - 2; k >= 0; k--) {
                above[k] = at[k] >= 0 ? k : above[k + 1];
            }
            below[0] = -1;
            for (int k = 1; k < CUTS; k++) {
                below[k] = at[k - 1] >= 0 ? k - 1 : below[k - 1];
            }

            double[][] nextPitch = new double[2][CUTS];
            int[][] nextTick = new int[2][CUTS];
            for (int k = 0; k < CUTS; k++) {
                double here;
                if (above[k] >= 0 && below[k] >= 0) {
                    here = oneHand(notes.get(at[below[k]]), notes.get(at[above[k]])) ? SPLIT_ONE_HAND
                            : -Math.max(0, Math.min(above[k] - below[k], GAP_CAP) - GAP_FREE);
                } else {
                    double away = above[k] >= 0 ? above[k] - k + 0.5 : k - 0.5 - below[k];
                    here = Math.max(0, MARGIN - away) * MARGIN_WEIGHT + (above[k] >= 0 ? 0 : ALL_LOWER);
                }
                for (int layer = 0; layer < 2; layer++) {
                    double sum = 0;
                    int n = 0;
                    for (int i : group) {
                        if ((notes.get(i).midi() < k) == (layer == 1)) {
                            sum += notes.get(i).midi();
                            n++;
                        }
                    }
                    double before = lastPitch[layer][from[k]];
                    nextPitch[layer][k] = before;
                    nextTick[layer][k] = lastTick[layer][from[k]];
                    if (n > 0) {
                        double pitch = sum / n;
                        double pause = PAUSE_PER_WHOLE * (now - nextTick[layer][k]) / (4.0 * Score.PPQ);
                        here += CONTINUITY * (before < 0 ? FIRST_GROUP : Math.min(CONTINUITY_CAP, Math.abs(pitch - before) + pause));
                        nextPitch[layer][k] = pitch;
                        nextTick[layer][k] = now;
                    }
                }
                here += CENTER_PULL * Math.abs(k - center);
                reach[k] += here;
                cameFrom[g][k] = (byte) from[k];
            }
            cost = reach;
            lastPitch = nextPitch;
            lastTick = nextTick;
        }
        int k = 0;
        for (int i = 1; i < CUTS; i++) {
            if (cost[i] < cost[k]) {
                k = i;
            }
        }
        boolean[] lower = new boolean[notes.size()];
        for (int g = count - 1; g >= 0; g--) {
            for (int i : groups.get(g)) {
                lower[i] = notes.get(i).midi() < k;
            }
            k = cameFrom[g][k] & 0xFF;
        }
        return lower;
    }

    /** 每个音高上正在响的音（notes 的下标），没有 = -1；同一个音高有几个时取最晚起音的。 */
    private static int[] soundingByPitch(List<Note> notes, List<Integer> sounding) {
        int[] at = new int[128];
        Arrays.fill(at, -1);
        for (int i : sounding) {
            int m = notes.get(i).midi();
            if (at[m] < 0 || notes.get(i).tick() >= notes.get(at[m]).tick()) {
                at[m] = i;
            }
        }
        return at;
    }

    /** 两个音是不是一只手弹的一个和弦：一起按下、一起松开、相距不超过一个八度。 */
    private static boolean oneHand(Note a, Note b) {
        return a.tick() == b.tick() && a.end() == b.end() && Math.abs(a.midi() - b.midi()) <= ONE_HAND;
    }

    /** 上面一层（lower = false）或下面一层的中位音高；这一层没有音时 NaN。 */
    private static double median(List<Note> notes, boolean[] lower, boolean wantLower) {
        List<Integer> pitches = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            if (lower[i] == wantLower) {
                pitches.add(notes.get(i).midi());
            }
        }
        if (pitches.isEmpty()) {
            return Double.NaN;
        }
        Collections.sort(pitches);
        int n = pitches.size();
        return (pitches.get((n - 1) / 2) + pitches.get(n / 2)) / 2.0;
    }

    // =========================================================== 一个声部里的音

    /** 一个声部（几条旋律线）分两层的结果：问某条旋律线第几个事件里的某个音在不在下面一层。 */
    public static final class Layers {
        private final Map<Long, Boolean> lower = new HashMap<>();

        private Layers() {
        }

        private static long key(int voice, int event, int midi) {
            return (long) voice << 40 | (long) event << 8 | midi;
        }

        public boolean isLower(int voice, int event, int midi) {
            return Boolean.TRUE.equals(lower.get(key(voice, event, midi)));
        }
    }

    /**
     * 这几条旋律线合起来分成两层；只有一层时返回 null。延音线连着的音算一个音，总在同一层。
     */
    public static Layers layers(List<Voice> voices) {
        List<Note> notes = new ArrayList<>();
        List<long[]> places = new ArrayList<>(); // 每个音占了哪些（旋律线, 事件, 音高）
        for (int v = 0; v < voices.size(); v++) {
            Map<Integer, Integer> tied = new HashMap<>(); // 音高 -> 上一个事件用延音线连过来的那个音的下标
            List<Event> events = voices.get(v).events();
            for (int e = 0; e < events.size(); e++) {
                Map<Integer, Integer> next = new HashMap<>();
                if (events.get(e) instanceof ChordEvent chord) {
                    for (NotePitch pitch : chord.pitches()) {
                        Integer index = tied.get(pitch.midi());
                        if (index == null) {
                            index = notes.size();
                            notes.add(new Note(chord.tick(), chord.endTick(), pitch.midi()));
                            places.add(new long[0]);
                        } else {
                            Note head = notes.get(index);
                            notes.set(index, new Note(head.tick(), chord.endTick(), head.midi()));
                        }
                        long[] old = places.get(index);
                        long[] grown = Arrays.copyOf(old, old.length + 1);
                        grown[old.length] = Layers.key(v, e, pitch.midi());
                        places.set(index, grown);
                        if (pitch.tieNext()) {
                            next.put(pitch.midi(), index);
                        }
                    }
                }
                tied = next;
            }
        }
        boolean[] lower = lowerLayer(notes);
        if (lower == null) {
            return null;
        }
        Layers out = new Layers();
        for (int i = 0; i < notes.size(); i++) {
            for (long place : places.get(i)) {
                out.lower.put(place, lower[i]);
            }
        }
        return out;
    }
}
