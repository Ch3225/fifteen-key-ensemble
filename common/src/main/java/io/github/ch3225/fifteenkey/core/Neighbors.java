package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * 周围的演奏（决策 #33）：谱子里没在跟的声部、附近的玩家。每一个分到一种小图形，它弹到哪个音，那个键的下方就闪一下这个图形；
 * 平时什么都不显示。整个键亮起来只表示跟着的声部。
 *
 * <p><b>谁有图形</b>：一共五种图形。先来的先给，自动给到 {@link #AUTO_LIMIT} 个为止，其中一份谱子最多占 {@link #AUTO_PARTS} 个
 * （主声部和最显眼的伴奏，见 {@link FollowTrack#partsByProminence}）。已经给了的不会被后来的挤掉。
 * 玩家在右边的名单里可以逐个打开、关掉、换图形，选过的在游戏运行期间记住，打开的不受三个的限制。
 * 玩家停下 {@link #PLAYER_TIMEOUT} 秒、谱子停下时离开名单，图形让出来，排在后面的补上。</p>
 */
final class Neighbors {
    static final int SHAPES = 5;
    static final int AUTO_LIMIT = 3;
    static final int AUTO_PARTS = 2;
    /** 一句弹完换口气不算停。 */
    static final double PLAYER_TIMEOUT = 6;

    private static final int STAR5 = 0;
    private static final int STAR4 = 1;
    private static final int TRIANGLE = 2;
    private static final int DOT = 3;
    private static final int SQUARE = 4;
    /** 没指定图形时按这个顺序找空着的：主声部总想要五角星，其他人尽量把它留着。 */
    private static final int[] FOR_LEAD = {STAR5, STAR4, TRIANGLE, DOT, SQUARE};
    private static final int[] FOR_PART = {STAR4, SQUARE, DOT, TRIANGLE, STAR5};
    private static final int[] FOR_PLAYER = {TRIANGLE, DOT, SQUARE, STAR4, STAR5};

    /** 在名单里打开（true）或关掉（false）过的；没有 = 自动。 */
    private static final Map<String, Boolean> CHOSEN = new HashMap<>();
    /** 在名单里换过图形的。 */
    private static final Map<String, Integer> CHOSEN_SHAPE = new HashMap<>();

    static final class Source {
        final String key;
        /** 第几个声部；−1 = 玩家。 */
        final int part;
        /** 玩家的名字；声部的名字从谱子里取。 */
        final String name;
        /** 可以自动给图形。 */
        private boolean auto = true;
        private boolean lead;
        /** 分到的图形，−1 = 没有。 */
        private int shape = -1;
        /** 多久没弹了（秒）。 */
        private double quiet;
        /** 刚弹了一个音 = 1，很快暗下去。 */
        private double lit;

        private Source(String key, int part, String name) {
            this.key = key;
            this.part = part;
            this.name = name;
        }

        int shape() {
            return shape;
        }

        double lit() {
            return lit;
        }

        private boolean wanted() {
            return CHOSEN.getOrDefault(key, auto);
        }
    }

    /** 按先来后到排。 */
    private final List<Source> sources = new ArrayList<>();
    /** [图形][第几个按钮]：刚弹到 = 1，很快暗下去。 */
    private final double[][] flash;

    Neighbors(int keys) {
        flash = new double[SHAPES][keys];
    }

    List<Source> sources() {
        return sources;
    }

    // =========================================================== 每帧

    /** @param slotOf 按键编号现在是第几个按钮，−1 = 不在十五个键上 */
    void update(double dt, FollowSession session, List<FollowHost.Played> played, IntUnaryOperator slotOf) {
        double fade = Math.exp(-dt * 5.5);
        for (double[] row : flash) {
            for (int i = 0; i < row.length; i++) {
                row[i] *= fade;
            }
        }
        for (Source s : sources) {
            s.lit *= fade;
            s.quiet += dt;
        }
        listParts(session);
        for (FollowHost.Played p : played) {
            player(p).quiet = 0;
        }
        sources.removeIf(s -> s.part < 0 && s.quiet > PLAYER_TIMEOUT);
        deal();
        for (FollowTrack.Note n : session.takeOnsets()) {
            sources.stream().filter(s -> s.part == n.part()).findFirst().ifPresent(s -> hit(s, slotOf.applyAsInt(n.key())));
        }
        for (FollowHost.Played p : played) {
            hit(player(p), slotOf.applyAsInt(p.key()));
        }
    }

    /** 名单里的声部 = 正在放（或放到一半停着）的谱子里没在跟的声部，显眼的在前。 */
    private void listParts(FollowSession session) {
        FollowTrack track = session.track();
        List<Integer> parts = new ArrayList<>();
        String prefix = "";
        if (track != null && (session.isPlaying() || session.position() > 0)) {
            parts.addAll(track.partsByProminence());
            parts.remove((Integer) session.part());
            prefix = session.source().key() + "#";
        }
        // 一份谱子的声部算同时来的：在名单里排在一起，换跟的声部也不改变先后
        String piece = prefix;
        int at = sources.size();
        for (int i = sources.size() - 1; i >= 0; i--) {
            at = sources.get(i).part >= 0 && sources.get(i).key.startsWith(piece) ? i : at;
        }
        List<Source> old = sources.stream().filter(s -> s.part >= 0).toList();
        at -= (int) sources.subList(0, at).stream().filter(old::contains).count();
        sources.removeAll(old);
        for (int i = 0; i < parts.size(); i++) {
            int part = parts.get(i);
            Source s = old.stream().filter(o -> o.key.equals(piece + part)).findFirst().orElseGet(() -> new Source(piece + part, part, ""));
            s.auto = i < AUTO_PARTS;
            s.lead = part == track.partsByProminence().get(0);
            sources.add(at + i, s);
        }
    }

    private Source player(FollowHost.Played p) {
        String key = "player:" + p.player();
        for (Source s : sources) {
            if (s.key.equals(key)) {
                return s;
            }
        }
        Source s = new Source(key, -1, p.name());
        sources.add(s);
        return s;
    }

    private void deal() {
        for (Source s : sources) {
            if (!s.wanted()) {
                s.shape = -1;
            }
        }
        for (Source s : sources) {
            if (s.shape < 0 && s.wanted() && (CHOSEN.containsKey(s.key) || used() < AUTO_LIMIT)) {
                s.shape = pick(s);
            }
        }
    }

    private int pick(Source s) {
        Integer chosen = CHOSEN_SHAPE.get(s.key);
        if (chosen != null && isFree(chosen)) {
            return chosen;
        }
        for (int shape : s.lead ? FOR_LEAD : s.part >= 0 ? FOR_PART : FOR_PLAYER) {
            if (isFree(shape)) {
                return shape;
            }
        }
        return -1;
    }

    private boolean isFree(int shape) {
        return sources.stream().noneMatch(s -> s.shape == shape);
    }

    private int used() {
        return (int) sources.stream().filter(s -> s.shape >= 0).count();
    }

    private void hit(Source s, int slot) {
        s.lit = 1;
        if (s.shape >= 0 && slot >= 0) {
            flash[s.shape][slot] = 1;
        }
    }

    // =========================================================== 名单里的操作

    /** 五种图形都给出去了：再打开一个之前要先关掉一个。 */
    boolean isFull() {
        return used() >= SHAPES;
    }

    void toggle(Source s) {
        if (s.shape >= 0) {
            CHOSEN.put(s.key, false);
        } else if (!isFull()) {
            CHOSEN.put(s.key, true);
        }
        deal();
    }

    /** 换成下一种空着的图形。 */
    void nextShape(Source s) {
        for (int i = 1; s.shape >= 0 && i < SHAPES; i++) {
            int shape = (s.shape + i) % SHAPES;
            if (isFree(shape)) {
                s.shape = shape;
                CHOSEN_SHAPE.put(s.key, shape);
                return;
            }
        }
    }

    // =========================================================== 画

    /** 按钮下部、字母下面的一排：用到的图形居中排开，同一个图形在每个键上的位置都一样，互不遮挡。 */
    void render(Mesh m, KeyEffects.Place place, double size, double px) {
        List<Integer> row = sources.stream().map(s -> s.shape).filter(s -> s >= 0).sorted().toList();
        for (int j = 0; j < row.size(); j++) {
            double[] lights = flash[row.get(j)];
            for (int k = 0; k < lights.length; k++) {
                double lit = lights[k];
                if (lit < 0.02) {
                    continue;
                }
                double x = place.x(k) + (j - (row.size() - 1) / 2.0) * size * 0.175;
                double y = place.y(k) + size * 0.345;
                int rgb = KeyboardTheme.mix(KeyboardTheme.NOTE_ARGB[k % 7] & 0xFFFFFF, 0xFFFFFF, 0.6 + 0.4 * lit);
                glyph(m, row.get(j), x, y, size * (0.07 + 0.018 * lit), KeyboardTheme.withAlpha(rgb, (float) Math.min(1, lit * 1.5)), px);
            }
        }
    }

    /** 每种图形的轮廓，半径 1，从正上方开始顺时针。 */
    private static final double[][] OUTLINE = {star(5, 1.15, 0.52), star(4, 1.25, 0.45), polygon(3, 0, 1.15), polygon(24, 0, 0.88), polygon(4, 45, 1.12)};

    private static double[] star(int points, double outer, double inner) {
        double[] out = new double[points * 4];
        for (int i = 0; i < points * 2; i++) {
            double a = Math.PI * i / points;
            double r = i % 2 == 0 ? outer : inner;
            out[i * 2] = r * Math.sin(a);
            out[i * 2 + 1] = -r * Math.cos(a);
        }
        return out;
    }

    private static double[] polygon(int corners, double turn, double r) {
        double[] out = new double[corners * 2];
        for (int i = 0; i < corners; i++) {
            double a = Math.toRadians(turn + 360.0 * i / corners);
            out[i * 2] = r * Math.sin(a);
            out[i * 2 + 1] = -r * Math.cos(a);
        }
        return out;
    }

    /** 画一个图形，边缘羽化 px。 */
    static void glyph(Mesh m, int shape, double x, double y, double r, int color, double px) {
        double[] p = OUTLINE[shape];
        int clear = color & 0xFFFFFF;
        for (int i = 0; i < p.length; i += 2) {
            int k = (i + 2) % p.length;
            double ax = x + p[i] * r;
            double ay = y + p[i + 1] * r;
            double bx = x + p[k] * r;
            double by = y + p[k + 1] * r;
            double len = Math.max(1e-9, Math.hypot(bx - ax, by - ay));
            double nx = (by - ay) / len * px;
            double ny = -(bx - ax) / len * px;
            m.tri(x, y, color, ax, ay, color, bx, by, color);
            m.quad(ax, ay, color, bx, by, color, bx + nx, by + ny, clear, ax + nx, ay + ny, clear);
        }
    }
}
