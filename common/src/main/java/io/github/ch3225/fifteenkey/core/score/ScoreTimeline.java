package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 播放用时间轴：把声部展开成“发声音符”（延音线已合并），并按秒查询音符开/关事件。
 *
 * <ul>
 *   <li>延音线：tieNext 的音与同一旋律线下一个事件中、紧接其后的同音高合并成一个发声音符；
 *       接不上（悬空延音线）时按自身时长结束。</li>
 *   <li>力度取合并链第一个音（起音）的 velocity；滑音取链上最后一个非 null 的滑音（在链尾滑出）。</li>
 *   <li>秒数由 {@link TempoMap#secondsAt} 换算，支持变速与渐变。</li>
 *   <li>连音、记谱提示不影响播放（tick 已是实际时间）；力度记号/渐强渐弱目前不参与播放。</li>
 *   <li>查询结果按 {@link Part} 实例缓存。本类不是线程安全的，请在同一线程使用。</li>
 * </ul>
 */
public final class ScoreTimeline {
    /**
     * 一个发声音符。
     *
     * @param voice    旋律线下标（在 {@link Part#voices()} 中）
     * @param staff    所在谱表
     * @param midi     MIDI 音高
     * @param velocity 力度
     * @param gliss    滑音（可为 null）
     */
    public record SoundingNote(int voice, int staff, int midi, int velocity, int startTick, int endTick,
                               double startSec, double endSec, Glissando gliss) {
    }

    /** 事件类型：音符开 / 音符关。 */
    public enum Kind { ON, OFF }

    /** 带绝对秒数的音符开/关事件。 */
    public record PlaybackEvent(Kind kind, double seconds, SoundingNote note) {
    }

    /** 同一时刻先关后开（同音高重新起音不会被吞掉），再按旋律线、音高排序。 */
    private static final Comparator<PlaybackEvent> ORDER = Comparator
            .comparingDouble(PlaybackEvent::seconds)
            .thenComparingInt(e -> e.kind() == Kind.OFF ? 0 : 1)
            .thenComparingInt(e -> e.note().voice())
            .thenComparingInt(e -> e.note().midi());

    private final Score score;
    private final Map<Part, PlaybackEvent[]> cache = new IdentityHashMap<>();

    public ScoreTimeline(Score score) {
        this.score = Objects.requireNonNull(score, "score");
    }

    public Score score() {
        return score;
    }

    /** 该声部的全部发声音符（用本乐谱的速度表）。 */
    public List<SoundingNote> soundingNotes(Part part) {
        return soundingNotes(part, score.tempo());
    }

    /** 该声部的全部发声音符，按起始 tick、旋律线、音高排序。 */
    public static List<SoundingNote> soundingNotes(Part part, TempoMap tempo) {
        List<SoundingNote> out = new ArrayList<>();
        List<Voice> voices = part.voices();
        for (int vi = 0; vi < voices.size(); vi++) {
            Voice v = voices.get(vi);
            List<Open> done = new ArrayList<>();
            Map<Integer, Open> pending = new HashMap<>();
            for (Event e : v.events()) {
                Map<Integer, Open> next = new HashMap<>();
                if (e instanceof ChordEvent c) {
                    for (NotePitch p : c.pitches()) {
                        Open o = pending.get(p.midi());
                        if (o != null && o.end == c.tick()) {
                            pending.remove(p.midi());
                            o.end = c.endTick();
                            if (p.gliss() != null) o.gliss = p.gliss();
                        } else {
                            o = new Open(p.midi(), c.velocity(), c.tick(), c.endTick(), p.gliss());
                        }
                        if (p.tieNext()) {
                            Open dup = next.put(p.midi(), o);
                            if (dup != null) done.add(dup);
                        } else {
                            done.add(o);
                        }
                    }
                }
                // 没被接上的延音线按已有长度结束
                done.addAll(pending.values());
                pending = next;
            }
            done.addAll(pending.values());
            for (Open o : done) {
                out.add(new SoundingNote(vi, v.staff(), o.midi, o.velocity, o.start, o.end,
                        tempo.secondsAt(o.start), tempo.secondsAt(o.end), o.gliss));
            }
        }
        out.sort(Comparator.comparingInt(SoundingNote::startTick)
                .thenComparingInt(SoundingNote::voice)
                .thenComparingInt(SoundingNote::midi));
        return out;
    }

    /**
     * 时间窗 [fromSec, toSec) 内的音符开/关事件（按时间排序；同一时刻先关后开）。
     * 连续的时间窗不会重复或遗漏事件。
     */
    public List<PlaybackEvent> notesBetween(Part part, double fromSec, double toSec) {
        PlaybackEvent[] ev = cache.computeIfAbsent(part, p -> buildEvents(p, score.tempo()));
        if (!(toSec > fromSec)) return List.of();
        int lo = lowerBound(ev, fromSec);
        int hi = lowerBound(ev, toSec);
        return List.of(Arrays.copyOfRange(ev, lo, hi));
    }

    /** 全曲结束时刻（秒）。 */
    public double endSeconds() {
        return score.tempo().secondsAt(score.endTick());
    }

    private static PlaybackEvent[] buildEvents(Part part, TempoMap tempo) {
        List<SoundingNote> notes = soundingNotes(part, tempo);
        PlaybackEvent[] ev = new PlaybackEvent[notes.size() * 2];
        int i = 0;
        for (SoundingNote n : notes) {
            ev[i++] = new PlaybackEvent(Kind.ON, n.startSec(), n);
            ev[i++] = new PlaybackEvent(Kind.OFF, n.endSec(), n);
        }
        Arrays.sort(ev, ORDER);
        return ev;
    }

    /** 第一个 seconds ≥ sec 的下标。 */
    private static int lowerBound(PlaybackEvent[] ev, double sec) {
        int lo = 0, hi = ev.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ev[mid].seconds() < sec) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** 合并延音线时的可变中间状态。 */
    private static final class Open {
        final int midi;
        final int velocity;
        final int start;
        int end;
        Glissando gliss;

        Open(int midi, int velocity, int start, int end, Glissando gliss) {
            this.midi = midi;
            this.velocity = velocity;
            this.start = start;
            this.end = end;
            this.gliss = gliss;
        }
    }
}
