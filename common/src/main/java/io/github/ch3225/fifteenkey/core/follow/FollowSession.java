package io.github.ch3225.fifteenkey.core.follow;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 跟弹的全部状态：跟哪份谱子、哪个声部、现在到哪、弹对了哪些。不画东西，不依赖 Minecraft。
 *
 * <p>谱子有两类：音乐盒的进度由音乐盒决定，这里只跟着走；副手的总谱和乐谱由玩家自己按播放，进度在这里走，
 * 可以选实时（照常往前走）或练习（没弹对就停在那个音上等）。</p>
 */
public final class FollowSession {
    public enum Kind { BOX, HAND, SHEET }

    /**
     * 一份可以跟的谱子。
     *
     * @param offhand 拿在副手上（打开界面时默认选中）
     * @param score   取总谱；还没拿到时返回 null。只对选中的那份调用
     * @param failed  读不出来
     * @param seconds 音乐盒现在的位置（其它种类不用）
     * @param loop    音乐盒循环一遍的长度，0 = 不循环
     * @param slowed  音乐盒被调得比原速慢（其它种类不用）
     */
    public record Source(Kind kind, String key, String title, boolean offhand, Supplier<Score> score, boolean failed,
                         double seconds, double loop, boolean slowed) {
        public Source(Kind kind, String key, String title, boolean offhand, Supplier<Score> score, boolean failed,
                      double seconds, double loop) {
            this(kind, key, title, offhand, score, failed, seconds, loop, false);
        }
    }

    /** 画面上要画的一遍：pass = 第几遍（循环时下一遍的开头要提前出现），tick = 对这一遍来说现在在哪。 */
    public record View(int pass, double tick) {
    }

    public enum State { PENDING, HIT, MISSED }

    /**
     * 跟着的声部弹完一遍的结算。只看每个音中没中，不算连击（决策 #63）。
     *
     * @param title    曲名
     * @param notes    这个声部里够得着的音一共多少个（没弹到的那一段也算在内）
     * @param hit      其中弹中的
     * @param seconds  整首曲子多长（秒）
     * @param practice 练习模式下弹的（没弹对就停下来等，所以总是全中）
     * @param box      跟的是音乐盒；否则是自己手里的谱子
     * @param slowed   音乐盒被调得比原速慢（决策 #65；seconds 是照调过的速度算的）
     */
    public record Result(String title, int notes, int hit, double seconds, boolean practice, boolean box, boolean slowed) {
        public Result(String title, int notes, int hit, double seconds, boolean practice, boolean box) {
            this(title, notes, hit, seconds, practice, box, false);
        }

        /** 一个都没漏。 */
        public boolean allHit() {
            return notes > 0 && hit == notes;
        }
    }

    /** 弹得早一点、晚一点都算对：四成拍，但不短于 0.1 秒、不长于 0.22 秒。 */
    private static final double WINDOW_BEATS = 0.4;
    private static final double WINDOW_MIN = 0.10;
    private static final double WINDOW_MAX = 0.22;
    /** 音乐盒的位置往回跳超过这么多秒，就是换了一次播放（而不是时钟微调）。 */
    private static final double BOX_JUMP = 0.25;
    private static final int TRACK_CACHE = 8;
    /** 找正在响的音时往前看多久（秒）：比这更早开始的长音就不管了。 */
    private static final double LONGEST_NOTE = 12;
    private static final int NO_PART = -1;

    /** 两帧之间走了这么多秒以上就当作跳了进度；跳到（或开始于）一个音刚起的地方时，这么一点点晚到的也算上。 */
    private static final double ONSET_GAP = 0.5;
    private static final double ONSET_LATE = 0.05;

    /** 每份谱子上次选的声部（整个游戏运行期间有效）。 */
    private static final Map<String, Integer> REMEMBERED_PART = new HashMap<>();
    private static boolean rememberedPractice;

    private final Map<String, FollowTrack> tracks = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, FollowTrack> eldest) {
            return size() > TRACK_CACHE;
        }
    };
    private List<Source> sources = List.of();
    private boolean boxPlaying;
    private Source source;
    private String chosenKey;
    private FollowTrack track;
    private int part = NO_PART;
    private boolean partJustSet;

    private boolean practice = rememberedPractice;
    private boolean running;
    private boolean waiting;
    /** 自己播放的位置（秒），以及从哪里开始算数（跳过去的音不用补弹）。 */
    private double own;
    /** own 是哪份谱子的位置：被音乐盒打断、之后再回来时接着用。 */
    private String ownKey;
    private double from;
    /** 练习模式里下一个还没确认弹过的音。 */
    private int cursor;

    /** 音乐盒上一帧的位置（不折回）。 */
    private double boxSeconds;

    private int pass;
    private double local;
    private final Set<Long> hits = new HashSet<>();
    /**
     * 过了判定时间还没弹中的音，按它过去的那一刻定：当时在十五个键上 = 漏弹（missed），当时够不着 = 不算数（passedBy）。
     * 之后玩家再移键位、换八度，这些音怎么算都不变。
     */
    private final Set<Long> missed = new HashSet<>();
    private final Set<Long> passedBy = new HashSet<>();
    /** 这一遍看到哪了（秒）；NaN = 还没开始看，或者位置跳过了。 */
    private double watched = Double.NaN;
    /** 弹对了而且还按着的音：按键编号 → (遍, 音)。 */
    private final Map<Integer, Long> held = new HashMap<>();
    private long last;
    private boolean started;
    /** 这一遍结算过了没有；结算出来还没被取走的那一份。 */
    private boolean settled;
    private Result pending;

    private static long id(int pass, int note) {
        return (long) pass << 32 | note;
    }

    // =========================================================== 每帧

    /**
     * @param available  现在能跟的谱子
     * @param instrument 手里的乐器编号，用来默认选同乐器的声部
     * @param reachable  某个按键编号现在在不在十五个键上
     */
    public void update(long now, List<Source> available, int instrument, IntPredicate reachable) {
        updateByNote(now, available, instrument, n -> reachable.test(n.key()));
    }

    /** 同上；reachable 按谱子里的音判断：跟随转调时，一个音弹不弹得到要看它那一刻的位置，不看现在的。 */
    public void updateByNote(long now, List<Source> available, int instrument, Predicate<FollowTrack.Note> reachable) {
        double dt = started ? Math.max(0, Math.min(0.1, (now - last) / 1e9)) : 0;
        last = now;
        started = true;
        sources = available;
        boxPlaying = available.stream().anyMatch(s -> s.kind() == Kind.BOX);
        Source next = pick(available);
        boolean changed = next == null ? source != null : source == null || !next.key().equals(source.key());
        if (changed) {
            settleEndedBox(reachable);
        }
        source = next;
        if (changed) {
            track = null;
            part = NO_PART;
            running = false;
            if (next != null && next.kind() != Kind.BOX && !next.key().equals(ownKey)) {
                ownKey = next.key();
                own = 0;
            }
        }
        if (source == null) {
            return;
        }
        boolean fresh = false;
        if (track == null) {
            track = tracks.get(source.key());
            if (track == null) {
                Score s = source.failed() ? null : source.score().get();
                if (s == null) {
                    return;
                }
                track = new FollowTrack(s);
                tracks.put(source.key(), track);
            }
            setPart(defaultPart(instrument));
            fresh = true;
        }
        if (source.kind() == Kind.BOX) {
            double s = source.seconds();
            double loop = source.loop();
            int p = loop > 0 && s >= 0 ? (int) Math.floor(s / loop) : 0;
            // 刚接上这只音乐盒时 setPart 已经清过了：它放到第几遍都从这里算起，不替没看着的那一遍结算
            if (!fresh && s < boxSeconds - BOX_JUMP) { // 重新开始，或者改了循环设置：之前弹对的不算数了
                resetJudging(-1e9);
            } else if (!fresh && p != pass) {
                settle(reachable, true); // 最后一个音贴着结尾时，上一遍还没来得及结算
                hits.removeIf(h -> h >> 32 < p);
                missed.clear();
                passedBy.clear();
                watched = Double.NaN;
                settled = false;
            }
            boxSeconds = s;
            pass = p;
            local = s - p * loop;
        } else {
            advanceOwn(dt, reachable);
            pass = 0;
            local = own;
        }
        if (isPlaying()) {
            watch(reachable);
            settle(reachable, false);
        }
    }

    /** 玩家选过的优先，其次是现在这份，再其次是最近的音乐盒、副手上的谱子。背包里的乐谱要玩家自己选。 */
    private Source pick(List<Source> available) {
        Source best = null;
        int bestRank = 0;
        for (Source s : available) {
            int rank = !usable(s) ? 0
                    : s.key().equals(chosenKey) ? 3
                    : source != null && s.key().equals(source.key()) ? 2
                    : s.kind() == Kind.BOX || s.offhand() ? 1 : 0;
            if (rank > bestRank) {
                best = s;
                bestRank = rank;
            }
        }
        return best;
    }

    /** 附近有音乐盒在放时，自己放的谱子不能用：两首曲子混在一起，会打扰周围的人。 */
    public boolean usable(Source s) {
        return s.kind() == Kind.BOX || !boxPlaying;
    }

    /** 上次选过就用上次的；否则选和手里乐器相同的声部；再否则：自己拿着的谱子选第一个声部，音乐盒先不跟。 */
    private int defaultPart(int instrument) {
        Integer r = REMEMBERED_PART.get(FollowHost.pieceOf(source.key())); // 按曲子记：音乐盒换了速度不用重选
        if (r != null && r < track.partCount()) {
            return r;
        }
        for (int p = 0; p < track.partCount(); p++) {
            if (instrument >= 0 && track.partInstrument(p) == instrument) {
                return p;
            }
        }
        return source.kind() == Kind.BOX || track.partCount() == 0 ? NO_PART : 0;
    }

    private void advanceOwn(double dt, Predicate<FollowTrack.Note> reachable) {
        waiting = false;
        if (!running) {
            return;
        }
        double to = own + dt;
        if (practice && part >= 0) {
            List<FollowTrack.Note> notes = track.notes();
            while (cursor < notes.size() && notes.get(cursor).start() <= to) {
                FollowTrack.Note n = notes.get(cursor);
                if (n.part() == part && n.start() >= from && reachable.test(n) && !hits.contains(id(0, n.id()))) {
                    to = Math.max(own, Math.min(to, n.start()));
                    waiting = true;
                    break;
                }
                cursor++;
            }
        }
        own = to;
        if (own >= track.endSeconds()) { // 放完了：回到开头
            settle(reachable, true);
            own = 0;
            running = false;
        }
    }

    private void resetJudging(double at) {
        hits.clear();
        held.clear();
        missed.clear();
        passedBy.clear();
        watched = Double.NaN;
        from = at;
        cursor = track == null ? 0 : track.firstFrom(at);
        waiting = false;
        settled = false;
    }

    // =========================================================== 结算

    /**
     * 把刚过了判定时间的音记下来：没弹中的，当时在十五个键上就算漏弹，够不着就不算数。
     * 没看着的那一段（位置跳过去了、半路才接上）不记，结算时再按那时的键位定。
     */
    private void watch(Predicate<FollowTrack.Note> reachable) {
        if (track == null || part < 0) {
            watched = Double.NaN;
            return;
        }
        if (Double.isNaN(watched) || local - watched > ONSET_GAP) {
            watched = local;
            return;
        }
        if (local <= watched) { // 音乐盒的时钟往回微调了一点：等它走回来
            return;
        }
        List<FollowTrack.Note> all = track.notes();
        for (int i = track.firstFrom(watched - WINDOW_MAX); i < all.size() && all.get(i).start() + WINDOW_MIN <= local; i++) {
            FollowTrack.Note n = all.get(i);
            double end = n.start() + window(n);
            long id = id(pass, n.id());
            if (n.part() == part && end > watched && end <= local && !hits.contains(id)) {
                (reachable.test(n) ? missed : passedBy).add(id);
            }
        }
        watched = local;
    }

    /** 跟着的声部最后一个起音的音；这个声部没有音 = null。 */
    private FollowTrack.Note lastOfPart() {
        List<FollowTrack.Note> all = track.notes();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).part() == part) {
                return all.get(i);
            }
        }
        return null;
    }

    /**
     * 跟着的声部这一遍弹完了（它最后一个音的判定时间过了）就结算一次，记下来等 {@link #takeResult} 取。
     * 弹中的都算；没弹中的看它过去的那一刻在不在十五个键上（见 {@link #watch}），够不着的不算。
     * 跳过去没弹的那一段照样算在总数里，所以只有从头弹到尾才可能全中。
     *
     * @param force 不看位置，现在就结算（这一遍要翻篇了）
     */
    private void settle(Predicate<FollowTrack.Note> reachable, boolean force) {
        if (settled || track == null || part < 0) {
            return;
        }
        if (!force) {
            FollowTrack.Note last = lastOfPart();
            if (last == null || local <= last.start() + window(last)) {
                return;
            }
        }
        settled = true;
        int notes = 0;
        int hit = 0;
        for (FollowTrack.Note n : track.notes()) {
            if (n.part() != part) {
                continue;
            }
            long id = id(pass, n.id());
            if (hits.contains(id)) {
                notes++;
                hit++;
            } else if (missed.contains(id) || !passedBy.contains(id) && reachable.test(n)) {
                notes++; // 漏弹的；没看着的那些按现在的键位定
            }
        }
        if (notes > 0) {
            // 音乐盒总是实时的：记着的“练习模式”只管玩家自己按播放的谱子
            boolean box = source.kind() == Kind.BOX;
            pending = new Result(track.score().meta().title(), notes, hit, track.endSeconds(),
                    practice && !box, box, box && source.slowed());
        }
    }

    /**
     * 不循环的音乐盒放完就从“现在能跟的谱子”里消失了。跟着的声部最后一个音贴着结尾时，它的判定时间还没过，
     * 平常的结算来不及：最后一个音已经起音了，就在换掉这只音乐盒之前补上。半路停下、走开的不算弹完。
     */
    private void settleEndedBox(Predicate<FollowTrack.Note> reachable) {
        if (source == null || source.kind() != Kind.BOX || track == null || part < 0) {
            return;
        }
        FollowTrack.Note last = lastOfPart();
        if (last != null && local >= last.start()) {
            settle(reachable, true);
        }
    }

    /** 上次问过之后弹完的那一遍的结算；没有 = null。每帧问一次，每一遍只给一次。 */
    public Result takeResult() {
        Result r = pending;
        pending = null;
        return r;
    }

    // =========================================================== 弹

    /** 按下了按键编号 key 的音。对上了谱子里该弹的音时返回 true。 */
    public boolean press(int key) {
        return press(n -> n.key() == key) != null;
    }

    /** 按下了一个键，match = 谱子里的哪些音归这个键弹。对上了该弹的音时返回那个音（几个都对得上时取时间最近的），否则 null。 */
    public FollowTrack.Note press(Predicate<FollowTrack.Note> match) {
        if (track == null || part < 0 || !isPlaying()) {
            return null;
        }
        long best = -1;
        FollowTrack.Note found = null;
        double bestGap = Double.MAX_VALUE;
        for (int v = 0; v < 2; v++) {
            if (v == 1 && !looping()) {
                break;
            }
            double at = v == 0 ? local : local - source.loop();
            for (int i = track.firstFrom(at - WINDOW_MAX); i < track.notes().size(); i++) {
                FollowTrack.Note n = track.notes().get(i);
                double gap = Math.abs(n.start() - at);
                if (n.start() > at + WINDOW_MAX) {
                    break;
                }
                if (n.part() == part && n.start() >= from && gap <= window(n) && gap < bestGap
                        && !hits.contains(id(pass + v, n.id())) && match.test(n)) {
                    best = id(pass + v, n.id());
                    found = n;
                    bestGap = gap;
                }
            }
        }
        if (found != null) {
            hits.add(best);
            held.put(found.key(), best);
        }
        return found;
    }

    /** 按键编号 key 正按着的那个弹对了的音，没有 = null。 */
    public FollowTrack.Note heldNote(int key) {
        Long h = held.get(key);
        return h == null || track == null ? null : track.notes().get((int) (h & 0xFFFFFFFFL));
    }

    public void release(int key) {
        held.remove(key);
    }

    /** 这个键正按着一个弹对了、还没到结束的音。 */
    public boolean sustaining(int key) {
        Long h = held.get(key);
        if (h == null || track == null || waiting) {
            return false;
        }
        double tick = track.tickAt(local) - (h >> 32 > pass ? 1e9 : 0);
        FollowTrack.Note n = track.notes().get((int) (h & 0xFFFFFFFFL));
        return tick >= n.startTick() && tick < n.offTick();
    }

    /**
     * 跟着的声部正在演奏这个音的话，已经响了几秒；没有在响、没在播放、不跟弹时 = −1（别的声部见 {@link #takeOnsets}）。
     * 练习模式停下来等的时候一直是 0。
     */
    public double soundingFor(int key) {
        return soundingFor(n -> n.key() == key);
    }

    /** 同上，match = 哪些音算。 */
    public double soundingFor(Predicate<FollowTrack.Note> match) {
        if (track == null || !isPlaying() || part < 0) {
            return -1;
        }
        double tick = track.tickAt(local);
        double best = -1;
        List<FollowTrack.Note> notes = track.notes();
        for (int i = track.firstFrom(local - LONGEST_NOTE); i < notes.size() && notes.get(i).start() <= local; i++) {
            FollowTrack.Note n = notes.get(i);
            if (n.part() == part && tick < n.offTick() && match.test(n)) {
                best = local - n.start(); // 按起音排序，留下最晚开始的那个
            }
        }
        return best;
    }

    /** 上次问到哪了：哪份谱子、第几遍、多少秒。 */
    private FollowTrack askedTrack;
    private int askedPass;
    private double askedAt;

    /** 上次问过之后起音的音，所有声部的都有。每帧问一次；跳了进度时中间的不补。 */
    public List<FollowTrack.Note> takeOnsets() {
        if (track == null || !isPlaying()) {
            askedTrack = null;
            return List.of();
        }
        boolean wrapped = looping() && pass == askedPass + 1;
        if (track == askedTrack && pass == askedPass && local < askedAt && askedAt - local < ONSET_GAP) {
            return List.of(); // 音乐盒的时钟往回微调了一点：等它走到问过的地方再接着报，免得同一个音报两次
        }
        boolean jumped = track != askedTrack || !wrapped && (local < askedAt || local - askedAt > ONSET_GAP);
        double after = jumped ? local - ONSET_LATE : askedAt;
        List<FollowTrack.Note> out = new ArrayList<>();
        if (wrapped && !jumped) { // 上一遍的最后几个音
            collectOnsets(askedAt, Double.MAX_VALUE, out);
            after = -Double.MAX_VALUE;
        }
        collectOnsets(after, local, out);
        askedTrack = track;
        askedPass = pass;
        askedAt = local;
        return out;
    }

    /** 起音在 (after, upTo] 里的音。 */
    private void collectOnsets(double after, double upTo, List<FollowTrack.Note> out) {
        List<FollowTrack.Note> notes = track.notes();
        for (int i = track.firstFrom(Math.nextUp(after)); i < notes.size() && notes.get(i).start() <= upTo; i++) {
            out.add(notes.get(i));
        }
    }

    private double window(FollowTrack.Note n) {
        double beat = 60.0 / track.score().tempo().bpmAt(n.startTick());
        return Math.max(WINDOW_MIN, Math.min(WINDOW_MAX, beat * WINDOW_BEATS));
    }

    /** 某一遍里的某个音弹得怎么样了。 */
    public State state(int notePass, FollowTrack.Note n) {
        if (hits.contains(id(notePass, n.id()))) {
            return State.HIT;
        }
        if (n.start() < from || notePass == pass && local > n.start() + window(n)) {
            return State.MISSED;
        }
        return State.PENDING;
    }

    /** 要画的几遍：现在这一遍；循环时再加上下一遍（在这一遍快结束时，它的开头已经要出现了）。 */
    public List<View> views() {
        if (track == null) {
            return List.of();
        }
        View now = new View(pass, track.tickAt(local));
        return looping() ? List.of(now, new View(pass + 1, track.tickAt(local - source.loop()))) : List.of(now);
    }

    private boolean looping() {
        return source.kind() == Kind.BOX && source.loop() > 0;
    }

    // =========================================================== 控件用

    public List<Source> sources() {
        return sources;
    }

    /** 现在跟的谱子，没有 = null。 */
    public Source source() {
        return source;
    }

    /** null = 没有谱子或还没读到。 */
    public FollowTrack track() {
        return track;
    }

    public void choose(Source s) {
        if (usable(s)) {
            chosenKey = s.key();
        }
    }

    /** 选中的声部，-1 = 不跟弹。 */
    public int part() {
        return part;
    }

    public void choosePart(int p) {
        if (source != null) {
            REMEMBERED_PART.put(FollowHost.pieceOf(source.key()), p);
        }
        setPart(p);
    }

    private void setPart(int p) {
        part = p;
        partJustSet = p >= 0;
        resetJudging(source != null && source.kind() == Kind.BOX ? -1e9 : own);
    }

    /** 刚换了声部：界面据此把十五键移到最合适的位置。只返回一次 true。 */
    public boolean takePartChange() {
        boolean b = partJustSet;
        partJustSet = false;
        return b;
    }

    /** 由玩家自己按播放的谱子（副手的总谱、乐谱）。 */
    public boolean ownClock() {
        return track != null && source.kind() != Kind.BOX;
    }

    public boolean isRunning() {
        return running;
    }

    /** 正在等玩家弹对。 */
    public boolean isWaiting() {
        return waiting;
    }

    /** 正在放（停下来等玩家弹对也算）。不在放的时候不显示任何跟弹提示。 */
    public boolean isPlaying() {
        return source != null && (source.kind() == Kind.BOX || running);
    }

    public void togglePlay() {
        if (!ownClock()) {
            return;
        }
        if (running) {
            running = false;
        } else if (own <= 0) {
            restart();
        } else {
            running = true;
        }
    }

    /** 从头开始，前面留两个空小节（{@link io.github.ch3225.fifteenkey.core.play.LeadIn}）。 */
    public void restart() {
        if (ownClock()) {
            own = -track.leadSeconds();
            resetJudging(0);
            running = track.endSeconds() > 0;
        }
    }

    public void seek(double fraction) {
        if (ownClock()) {
            own = Math.max(0, Math.min(1, fraction)) * track.endSeconds();
            resetJudging(own);
        }
    }

    public boolean practice() {
        return practice;
    }

    public void setPractice(boolean on) {
        practice = on;
        rememberedPractice = on;
        resetJudging(own);
    }

    /** 现在的位置和终点（秒），给进度条用。 */
    public double position() {
        return local;
    }

    public double length() {
        return track == null ? 0 : track.endSeconds();
    }

    /** 界面关闭时调用。 */
    public void close() {
        tracks.clear();
        sources = new ArrayList<>();
        running = false;
        pending = null;
    }
}
