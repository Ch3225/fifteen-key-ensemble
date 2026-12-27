package io.github.ch3225.fifteenkey.core.play;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 节拍器的“拍子轨”（纯 Java）：把预备拍和（可选的）演奏中的拍子写成一份只有一个声部的总谱，交给播放引擎按普通总谱播放。
 *
 * <p>时间线（单位：服务端 tick，20 tick = 1 秒）：节拍器在第 0 tick 开始播放拍子轨；所有参加者以 {@code -leadIn}
 * 的进度开始（{@link #leadInTicks}），所以它们在第 leadIn tick 同时从乐曲开头起奏。拍子轨的第 0 小节就是预备拍：
 * 拍号 = 领奏总谱的第一个拍号，长度正好是 leadIn / 20 秒（速度为此微调，见 {@link #countInBpm100}，
 * 误差 &lt; 1 毫秒）；从第 1 小节起速度表、拍号表都是领奏总谱的原样后移一小节，所以演奏中的拍子与领奏总谱对齐。</p>
 *
 * <ul>
 *   <li>每小节按拍号的分子打 num 下（每下 = 一个分母时值，例如 3/4 三下四分、6/8 六下八分），第一下是重拍。</li>
 *   <li>重拍 / 弱拍用两个音高区分（{@link #ACCENT_MIDI} / {@link #NORMAL_MIDI}），乐器是特殊编号 {@link #CLICK_INSTRUMENT}，
 *       客户端见到它就放节拍声而不是 Music Maker 的乐器。</li>
 *   <li>事件写到 预备拍 + pieceSeconds + {@value #TAIL_SECONDS} 秒（不打拍子时后面是休止）；播放长度按
 *       {@link Score#playEndTick()} 算到那个位置所在小节的末尾（比曲子最多多静音运行一小节）。
 *       拍子轨在所有参加者结束之后才结束——节拍器“在运行”就等于拍子轨在播放。</li>
 * </ul>
 */
public final class ClickTrack {
    /** 节拍声的乐器编号（Music Maker 乐器表之外；客户端特殊处理）。 */
    public static final int CLICK_INSTRUMENT = 1000;
    /** 重拍（每小节第一下）的音高。 */
    public static final int ACCENT_MIDI = 84;
    /** 弱拍的音高。 */
    public static final int NORMAL_MIDI = 72;
    /** 重拍 / 弱拍的力度。 */
    public static final int ACCENT_VELOCITY = 127;
    public static final int NORMAL_VELOCITY = 100;
    /** 拍子轨在最长的参加者结束后再多放的秒数（静音）。 */
    public static final double TAIL_SECONDS = 0.25;
    /** 服务端每秒 tick 数。 */
    public static final int TICKS_PER_SECOND = 20;

    private ClickTrack() {
    }

    /**
     * 预备拍的音乐长度（tick）：一个整小节（第一个拍号）减去弱起——有弱起时弱起正好落在它自己的拍位上，
     * 拍子轨的小节线与领奏总谱真正的小节线对齐；没有弱起时就是一个整小节。
     */
    public static int countInTicks(Score lead) {
        TimeSigMap ts = lead.timeSigs();
        return ts.changeAtMeasure(0).measureTicks() - ts.pickupTicks();
    }

    /** 预备拍按领奏总谱初始速度、第一个拍号算的长度（秒，未取整）。 */
    public static double countInSeconds(Score lead) {
        int ticks = countInTicks(lead);
        if (lead.timeSigs().hasPickup()) {
            // 预备拍在领奏总谱的 tick 0 之前，按初始速度
            return ticks * 60.0 / ((double) Score.PPQ * lead.tempo().initialBpm100() / 100.0);
        }
        return lead.tempo().secondsAt(ticks);
    }

    /** 预备拍的服务端 tick 数 = round(预备拍秒数 × 20)，至少 1。 */
    public static int leadInTicks(Score lead) {
        return (int) Math.max(1, Math.round(countInSeconds(lead) * TICKS_PER_SECOND));
    }

    /** 预备拍有几下（起点早于预备拍结束的拍点数；没有弱起 = 领奏总谱第一个拍号的分子）。 */
    public static int countInBeats(Score lead) {
        TimeSigMap.Change c = lead.timeSigs().changeAtMeasure(0);
        int beat = 4 * Score.PPQ / c.den();
        return (countInTicks(lead) + beat - 1) / beat;
    }

    /** 让一小节（第一个拍号）正好是 leadInTicks / 20 秒的速度（bpm × 100，取整）。 */
    public static int countInBpm100(Score lead, int leadInTicks) {
        int measureTicks = countInTicks(lead);
        double bpm = measureTicks * 60.0 * TICKS_PER_SECOND / ((double) Score.PPQ * leadInTicks);
        return (int) Math.max(1, Math.round(bpm * 100));
    }

    /**
     * 中途加入的起始进度：节拍器的拍子轨已经播了 clickElapsedTicks，参加者的进度 = clickElapsedTicks − leadInTicks
     * （预备拍期间为负 = 与大家一起等；之后为正 = 从当前位置接着进来）。
     */
    public static long joinStartTicks(long clickElapsedTicks, int leadInTicks) {
        return clickElapsedTicks - leadInTicks;
    }

    /**
     * 建拍子轨总谱。
     *
     * @param lead              领奏总谱（取速度表、拍号表）
     * @param leadInTicks       预备拍 tick 数（通常 {@link #leadInTicks(Score)}）
     * @param pieceSeconds      预备拍之后要覆盖的秒数（最长的参加者的长度）
     * @param clicksDuringPiece 演奏中是否也打拍子
     */
    public static Score build(Score lead, int leadInTicks, double pieceSeconds, boolean clicksDuringPiece) {
        Objects.requireNonNull(lead, "lead");
        if (leadInTicks < 1) {
            throw new IllegalArgumentException("leadInTicks must be >= 1: " + leadInTicks);
        }
        double piece = Math.max(0, pieceSeconds);
        TimeSigMap.Change first = lead.timeSigs().changeAtMeasure(0);
        // 拍子轨的第 0 小节 = 预备拍（countInTicks）+ 弱起小节，合起来正好一个整小节；
        // 领奏总谱的 tick t 对应拍子轨的 t + m0，所以拍子轨的小节线正好落在领奏总谱真正的小节线上
        int m0 = countInTicks(lead);

        // 速度表：第 0 小节 = 预备拍速度；之后 = 领奏总谱原样后移 m0
        TempoMap lt = lead.tempo();
        TempoMap.Builder tb = TempoMap.builder().point(0, countInBpm100(lead, leadInTicks));
        boolean changeAtZero = false;
        for (TempoMap.Point p : lt.points()) {
            tb.point(p.tick() + m0, p.bpm100());
            changeAtZero |= p.tick() == 0;
        }
        for (TempoMap.Ramp r : lt.ramps()) {
            tb.ramp(r.tick() + m0, r.endTick() + m0, r.bpm0x100(), r.bpm1x100());
            changeAtZero |= r.tick() == 0;
        }
        if (!changeAtZero) {
            tb.point(m0, lt.initialBpm100());
        }
        TempoMap tempo = tb.build();

        // 拍号表：第 0 小节 = 第一个拍号；之后 = 领奏总谱原样后移一小节
        // （领奏总谱拍号表里存的是整小节号，弱起小节没有自己的一项，所以直接 +1 即可）
        List<TimeSigMap.Change> sigs = new ArrayList<>();
        sigs.add(new TimeSigMap.Change(0, first.num(), first.den()));
        for (TimeSigMap.Change c : lead.timeSigs().changes()) {
            sigs.add(new TimeSigMap.Change(c.measure() + 1, c.num(), c.den()));
        }

        List<Event> events = new ArrayList<>();
        addMeasureAt(events, 0, first, countInBeats(lead));
        if (clicksDuringPiece) {
            for (int m = 0; ; m++) {
                int start = lead.timeSigs().measureStartTick(m);
                if (lt.secondsAt(start) >= piece - 1e-9) {
                    break;
                }
                TimeSigMap.Change c = lead.timeSigs().changeAtMeasure(m);
                int beat = 4 * Score.PPQ / c.den();
                // 本小节里起点早于 piece 的拍子；弱起小节只含整小节拍位中落在弱起范围内的那几拍（靠右对齐）
                int metric = lead.timeSigs().metricStartTick(m);
                int bar = start + lead.timeSigs().barTicks(m);
                for (int b = 0; b < c.num(); b++) {
                    int at = metric + b * beat;
                    if (at < start) continue;
                    if (at >= bar || lt.secondsAt(at) >= piece - 1e-9) break;
                    addClick(events, at + m0, b == 0, c);
                }
            }
        }
        // 结尾：休止补到 预备拍 + piece + 尾巴
        int endTick = m0 + (int) Math.ceil(lt.tickAtSeconds(piece + TAIL_SECONDS) - 1e-9);
        int last = events.isEmpty() ? 0 : events.get(events.size() - 1).endTick();
        if (endTick > last) {
            events.add(RestEvent.of(last, endTick - last));
        }
        Part part = new Part("click", 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, events)));
        return new Score(new ScoreMeta("metronome", "", 1), tempo, new TimeSigMap(sigs), KeySigMap.C_MAJOR, List.of(part));
    }

    private static void addClick(List<Event> out, int at, boolean accent, TimeSigMap.Change c) {
        int beat = 4 * Score.PPQ / c.den();
        int len = Math.max(1, Math.min(beat / 2, Score.PPQ / 4));
        out.add(ChordEvent.of(at, len, accent ? ACCENT_VELOCITY : NORMAL_VELOCITY, accent ? ACCENT_MIDI : NORMAL_MIDI));
    }

    /** 从 start 起打 beats 下（每下一个分母时值，第一下重拍）。 */
    private static void addMeasureAt(List<Event> out, int start, TimeSigMap.Change c, int beats) {
        int beat = 4 * Score.PPQ / c.den();
        int len = Math.max(1, Math.min(beat / 2, Score.PPQ / 4));
        for (int b = 0; b < beats; b++) {
            boolean accent = b == 0;
            out.add(ChordEvent.of(start + b * beat, len, accent ? ACCENT_VELOCITY : NORMAL_VELOCITY,
                    accent ? ACCENT_MIDI : NORMAL_MIDI));
        }
    }
}
