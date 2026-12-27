package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.core.score.TempoMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 试听播放：从某个 tick 起把全部声部（各用自己的乐器）的音符开/关事件排成一张表，
 * 按注入时钟的经过时间逐个发给 {@link EditorHost}。起点之前就开始的音不播。
 *
 * <ul>
 *   <li><b>暂停</b>（{@link #pause}）：松开所有正在响的音，记下暂停的位置（播放线停在那里）；{@link #resume} 从那里继续
 *       （与引擎一致：暂停那一刻正在响的音继续时不补发，下一个起音照常）。{@link #stop} 取消暂停。暂停时 {@link #playing()} 为 false。</li>
 *   <li><b>循环</b>（{@link #loop}，整首）：播到结尾（整首的结束时刻，含结尾的休止）后<b>从乐曲开头（tick 0）</b>再来，
 *       不是从播放位置标记再来；第一遍照旧从标记开始。每一遍的事件时刻 = 乐谱时刻 + 遍数 × 一遍的长度，时钟不回绕，
 *       所以接缝处没有误差。播放中随时可以开关：关掉就把当前这一遍放完。</li>
 * </ul>
 */
final class Playback {
    /** 一个待发的事件。part 只用于排序（同一时刻先关后开，再按声部、音高）。 */
    record Ev(double sec, boolean on, int part, int instrument, int midi, int velocity) {
    }

    private static final Comparator<Ev> ORDER = Comparator.comparingDouble(Ev::sec)
            .thenComparingInt(e -> e.on() ? 1 : 0)
            .thenComparingInt(Ev::part).thenComparingInt(Ev::midi);

    private List<Ev> events = List.of();
    /** 整首（从 tick 0）的事件，循环时下一遍用。 */
    private List<Ev> allEvents = List.of();
    private int next;
    private long startNanos;
    private double startSec;
    /** 一遍的长度（秒）：整首的结束时刻（不早于最后一个松开）。 */
    private double passLen;
    /** 当前是第几遍（从 0 起）。 */
    private long pass;
    private TempoMap tempo;
    private boolean playing;
    private boolean paused;
    /** 暂停的位置（tick，一遍之内）。 */
    private double pausedTick;
    /** 循环开关（整首）；开关本身不随停止、播完复位。 */
    private boolean loop;
    private final Set<Long> sounding = new HashSet<>();

    boolean playing() {
        return playing;
    }

    boolean paused() {
        return paused;
    }

    boolean loop() {
        return loop;
    }

    void setLoop(boolean loop) {
        this.loop = loop;
    }

    /** 当前是第几遍（自检 / 测试用）。 */
    long pass() {
        return pass;
    }

    /** 开始播放；没有可播的音时返回 false（不进入播放状态）。 */
    boolean start(Score score, int fromTick, long now) {
        ScoreTimeline tl = new ScoreTimeline(score);
        List<Ev> all = new ArrayList<>();
        List<Ev> first = new ArrayList<>();
        double from = score.tempo().secondsAt(fromTick);
        double len = score.tempo().secondsAt(score.playEndTick());
        for (int pi = 0; pi < score.parts().size(); pi++) {
            Part p = score.parts().get(pi);
            for (ScoreTimeline.SoundingNote n : tl.soundingNotes(p)) {
                Ev on = new Ev(n.startSec(), true, pi, p.defaultInstrument(), n.midi(), n.velocity());
                Ev off = new Ev(n.endSec(), false, pi, p.defaultInstrument(), n.midi(), n.velocity());
                all.add(on);
                all.add(off);
                len = Math.max(len, n.endSec());
                if (n.startTick() >= fromTick) {
                    first.add(on);
                    first.add(off);
                }
            }
        }
        paused = false;
        if (first.isEmpty()) return false;
        all.sort(ORDER);
        first.sort(ORDER);
        events = first;
        allEvents = all;
        next = 0;
        startNanos = now;
        startSec = from;
        passLen = len;
        pass = 0;
        tempo = score.tempo();
        playing = true;
        sounding.clear();
        return true;
    }

    /** 当前播放到的秒数（乐谱时间，循环时不回绕：第 k 遍 = 乐谱时刻 + k × 一遍的长度）。 */
    double seconds(long now) {
        return startSec + (now - startNanos) / 1e9;
    }

    /** 当前这一遍之内的乐谱秒数，夹在 [0, 一遍的长度]。 */
    private double localSeconds(long now) {
        return Math.max(0, Math.min(seconds(now) - pass * passLen, passLen));
    }

    /** 播放线所在 tick（暂停时是暂停的位置）；没在播放也没暂停时为 -1。 */
    float playheadTick(long now) {
        if (paused) return (float) pausedTick;
        if (!playing) return -1f;
        return (float) tempo.tickAtSeconds(localSeconds(now));
    }

    /** 发出所有到时的事件；播完时停止并返回 true（循环时没有播完，接着下一遍）。 */
    boolean pump(long now, EditorHost host) {
        if (!playing) return false;
        double t = seconds(now);
        while (true) {
            while (next < events.size() && events.get(next).sec() <= t) {
                Ev e = events.get(next++);
                long key = (long) e.instrument() << 8 | e.midi();
                if (e.on()) {
                    host.noteOn(e.instrument(), e.midi(), e.velocity());
                    sounding.add(key);
                } else {
                    host.noteOff(e.instrument(), e.midi());
                    sounding.remove(key);
                }
            }
            if (next < events.size()) return false;
            if (!loop || !(passLen > 0)) {
                stop(host);
                return true;
            }
            // 本遍发完了：下一遍的事件 = 整首事件整体后移。停顿太久（卡住几遍）时直接跳到应在的那一遍，不补发中间的遍
            long due = (long) Math.floor(t / passLen);
            pass = Math.max(pass + 1, due);
            double shift = pass * passLen;
            List<Ev> shifted = new ArrayList<>(allEvents.size());
            for (Ev e : allEvents) {
                shifted.add(new Ev(e.sec() + shift, e.on(), e.part(), e.instrument(), e.midi(), e.velocity()));
            }
            events = shifted;
            next = 0;
        }
    }

    /** 暂停：松开所有正在响的音，记下位置；之后 {@link #resume} 从这里继续。没在播放时返回 false。 */
    boolean pause(long now, EditorHost host) {
        if (!playing) return false;
        pausedTick = tempo.tickAtSeconds(localSeconds(now));
        silence(host);
        playing = false;
        paused = true;
        events = List.of();
        return true;
    }

    /** 从暂停的位置继续；位置之后已经没有可播的音时返回 false（暂停取消，回到停止）。 */
    boolean resume(Score score, long now) {
        if (!paused) return false;
        // 暂停那一刻起音的音已经响过，从下一个 tick 起
        int from = (int) Math.ceil(pausedTick - 1e-6);
        return start(score, from, now);
    }

    /** 停止：松开所有正在响的音，并 allNotesOff；取消暂停。 */
    void stop(EditorHost host) {
        paused = false;
        if (!playing) return;
        playing = false;
        silence(host);
        events = List.of();
    }

    private void silence(EditorHost host) {
        for (long k : sounding) host.noteOff((int) (k >>> 8), (int) (k & 0xFF));
        sounding.clear();
        host.allNotesOff();
    }
}
