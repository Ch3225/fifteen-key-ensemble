package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.notate.Clef;
import io.github.ch3225.fifteenkey.core.notate.StaffPitch;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.DynamicMark;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.Hairpin;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.RestEvent;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffSplitter;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Tuplet;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.core.sheet.KeySignature;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 编辑操作：全部是纯函数 {@code Score -> Score}（模型是不可变记录）。请求不合法时抛 {@link EditException}，
 * 原乐谱不受影响；什么都没改时返回原对象本身。输入合法（{@code validate()} 为空）时结果也合法。
 *
 * <p>约定：
 * <ul>
 *   <li>一个发声的音就是一个事件，跨小节线也不拆；拆成延音片段是记谱层（{@code Notator}）的事。
 *       编辑器新建或改过时长的事件不带 {@code notated} / {@code tuplet} 提示（null）。休止不存（空隙即休止）。</li>
 *   <li>"某谱表的旋律线" = {@code Part.voices} 中第一条 staff 等于该谱表号的旋律线（{@link ScoreQuery#voiceOfStaff}），
 *       放音符时没有就在末尾新建。其余旋律线原样保留。</li>
 *   <li>覆盖规则：从更早开始、伸进 [tick, tick+时长) 的事件截短到 tick 结束；起点落在区间内的事件整个删除
 *       （即使它延伸到区间之外）。碰到一组三连音的任何一部分，整组删除（{@link Triplets}）。</li>
 *   <li>每次改动后，失去紧接同音高后继的延音线（{@code tieNext}）自动去掉，保证不留悬空延音线。</li>
 * </ul>
 */
public final class ScoreOps {
    /** 时间、音高等越界的翻译键前缀。 */
    private static final String ERR = "fifteen_key_ensemble.editor.error.";

    public static final String ERR_PART_OUT_OF_RANGE = ERR + "part_out_of_range";
    public static final String ERR_STAFF_OUT_OF_RANGE = ERR + "staff_out_of_range";
    public static final String ERR_TICK_OUT_OF_RANGE = ERR + "tick_out_of_range";
    public static final String ERR_BAD_DURATION = ERR + "bad_duration";
    public static final String ERR_PITCH_OUT_OF_RANGE = ERR + "pitch_out_of_range";
    public static final String ERR_SPELLING_MISMATCH = ERR + "spelling_mismatch";
    public static final String ERR_VELOCITY_OUT_OF_RANGE = ERR + "velocity_out_of_range";
    public static final String ERR_NOTE_NOT_FOUND = ERR + "note_not_found";
    public static final String ERR_EVENT_NOT_FOUND = ERR + "event_not_found";
    public static final String ERR_LAST_PART = ERR + "last_part";
    public static final String ERR_INVALID_PART = ERR + "invalid_part";
    public static final String ERR_INSTRUMENT_OUT_OF_RANGE = ERR + "instrument_out_of_range";
    /** 两行的旋律线合到一行放不下。 */
    public static final String ERR_STAFF_NOT_EMPTY = ERR + "staff_not_empty";
    /** 中央 C 及以上的音比以下的多：不能用低音谱表（低音谱表是给担任低音的声部用的）。 */
    public static final String ERR_STAFF_MOSTLY_HIGH = ERR + "staff_mostly_high";
    public static final String ERR_KEY_OUT_OF_RANGE = ERR + "key_out_of_range";
    public static final String ERR_TIME_SIG_INVALID = ERR + "time_sig_invalid";
    public static final String ERR_TEMPO_OUT_OF_RANGE = ERR + "tempo_out_of_range";
    /** 弱起长度不合法（负数、不短于一个小节）。 */
    public static final String ERR_PICKUP_INVALID = ERR + "pickup_invalid";
    /** 缩短弱起会把音符推到 tick 0 之前。 */
    public static final String ERR_PICKUP_NOTES_BEFORE_START = ERR + "pickup_notes_before_start";

    /** 三连音里的音不能单独改时值。 */
    public static final String ERR_IN_TRIPLET = ERR + "in_triplet";
    /** 会有三连音跨过小节线。 */
    public static final String ERR_TRIPLET_CROSSES_BAR = ERR + "triplet_crosses_bar";

    /** 速度范围（bpm × 100）：♩=20 ~ 300。 */
    public static final int MIN_BPM100 = 2000;
    public static final int MAX_BPM100 = 30000;

    /**
     * 移动音高的结果：新乐谱 + 该音的新位置（界面据此保持选中）。
     *
     * @param score 新乐谱
     * @param ref   移动后的音（同一事件，音高为新音高；并入已有同音高时指向那个音）
     */
    public record Moved(Score score, NoteRef ref) {
    }

    private ScoreOps() {
    }

    // ======================================================================
    // 音符
    // ======================================================================

    /**
     * 在某谱表的旋律线上放一个音。时长 = {@code value.nominalTicks()}。
     * 若该处恰有起点相同、时长相同的和弦 → 把音加进和弦（已有同 MIDI 音则不变，和弦保持原力度）；
     * 否则按覆盖规则清出 [tick, tick+时长)，再插入单音和弦。
     *
     * @param spellingOrNull 拼写，原样存储；null = 按调号自动
     * @param velocity       力度 1..127
     */
    public static Score putNote(Score s, int part, int staff, int tick, NotatedValue value, int midi,
                                Spelling spellingOrNull, int velocity) {
        Part p = part(s, part);
        checkStaff(p, staff);
        int dur = durationOf(value);
        checkSpan(tick, dur);
        checkMidi(midi);
        checkSpelling(spellingOrNull, midi);
        if (velocity < 1 || velocity > 127) throw new EditException(ERR_VELOCITY_OUT_OF_RANGE, velocity);

        int vi = ScoreQuery.voiceOfStaff(p, staff);
        List<Event> events = vi < 0 ? List.of() : p.voices().get(vi).events();
        NotePitch np = new NotePitch(midi, spellingOrNull, false, null);
        int at = indexStartingAt(events, tick);
        List<Event> out;
        if (at >= 0 && events.get(at) instanceof ChordEvent c && c.duration() == dur) {
            if (c.contains(midi)) return s;
            out = new ArrayList<>(events);
            out.set(at, withPitches(c, insertSorted(c.pitches(), np)));
        } else {
            out = clear(events, tick, tick + dur);
            insertEvent(out, new ChordEvent(tick, dur, List.of(np), velocity, null, null));
        }
        return withVoiceEvents(s, part, vi, staff, out);
    }

    /**
     * 在三连音的一个位置上放一个音（{@link Triplets#slots} 给出能放的位置）。那里已有同样长的音时加进和弦；
     * 还没有这一组时新建，原来从组的起点开始的音留作第一个音，其余位置补组里的休止。
     */
    public static Score putTripletNote(Score s, int part, int staff, Triplets.Slot slot, int midi, Spelling spellingOrNull,
                                       int velocity) {
        checkMidi(midi);
        checkSpelling(spellingOrNull, midi);
        if (velocity < 1 || velocity > 127) throw new EditException(ERR_VELOCITY_OUT_OF_RANGE, velocity);
        return putTriplet(s, part, staff, slot, new NotePitch(midi, spellingOrNull, false, null), velocity);
    }

    /** 把三连音的一个位置改成休止。那里没有这一组时按放音符的规则清出这一组的时间（起点上的音留作第一个音）。 */
    public static Score putTripletRest(Score s, int part, int staff, Triplets.Slot slot) {
        return putTriplet(s, part, staff, slot, null, 0);
    }

    private static Score putTriplet(Score s, int part, int staff, Triplets.Slot slot, NotePitch np, int velocity) {
        Part p = part(s, part);
        checkStaff(p, staff);
        int d = slot.duration();
        int span = slot.end() - slot.start();
        if (d <= 0 || span <= 0 || span % d != 0 || (slot.tick() - slot.start()) % d != 0) throw new EditException(ERR_BAD_DURATION);
        checkSpan(slot.start(), span);
        if (slot.tick() < slot.start() || slot.tick() + d > slot.end()) throw new EditException(ERR_TICK_OUT_OF_RANGE, slot.tick());
        int vi = ScoreQuery.voiceOfStaff(p, staff);
        if (vi < 0 && np == null) return s;
        List<Event> events = vi < 0 ? List.of() : p.voices().get(vi).events();
        return withVoiceEvents(s, part, vi, staff, Triplets.put(events, slot, np, velocity));
    }

    /** 在某谱表的旋律线上放休止：按覆盖规则清出 [tick, tick+时长)，不插入任何事件。 */
    public static Score putRest(Score s, int part, int staff, int tick, NotatedValue value) {
        Part p = part(s, part);
        checkStaff(p, staff);
        int dur = durationOf(value);
        checkSpan(tick, dur);
        int vi = ScoreQuery.voiceOfStaff(p, staff);
        if (vi < 0) return s;
        List<Event> out = clear(p.voices().get(vi).events(), tick, tick + dur);
        return withVoiceEvents(s, part, vi, staff, out);
    }

    /** 删除一个音；和弦删空则删除整个事件（三连音里的换成休止）。 */
    public static Score removeNote(Score s, NoteRef ref) {
        int idx = noteEventIndex(s, ref);
        List<Event> events = new ArrayList<>(events(s, ref.part(), ref.voice()));
        ChordEvent c = (ChordEvent) events.get(idx);
        List<NotePitch> ps = without(c.pitches(), ref.midi());
        if (ps.isEmpty()) events = Triplets.remove(events, idx);
        else events.set(idx, withPitches(c, ps));
        return withVoiceEvents(s, ref.part(), ref.voice(), -1, events);
    }

    /** 删除一个事件（和弦或显式休止）。 */
    public static Score removeEvent(Score s, EventRef ref) {
        int idx = eventIndex(s, ref);
        return withVoiceEvents(s, ref.part(), ref.voice(), -1, Triplets.remove(events(s, ref.part(), ref.voice()), idx));
    }

    /** 改音高（见 {@link #movePitch}）。 */
    public static Score setPitch(Score s, NoteRef ref, int midi, Spelling spellingOrNull) {
        return movePitch(s, ref, midi, spellingOrNull).score();
    }

    /**
     * 改音高并给出新位置。同音高时只改拼写；和弦里已有目标音高时，移动的音并进去（不重复，保留原有那个音）。
     * 移动的音去掉延音线（后继里恰有新音高时保留），保留滑音。
     */
    public static Moved movePitch(Score s, NoteRef ref, int midi, Spelling spellingOrNull) {
        int idx = noteEventIndex(s, ref);
        checkMidi(midi);
        checkSpelling(spellingOrNull, midi);
        List<Event> events = new ArrayList<>(events(s, ref.part(), ref.voice()));
        ChordEvent c = (ChordEvent) events.get(idx);
        NotePitch old = pitchOf(c, ref.midi());
        List<NotePitch> ps;
        if (midi == ref.midi()) {
            if (Objects.equals(old.spelling(), spellingOrNull)) return new Moved(s, ref);
            ps = new ArrayList<>(c.pitches());
            ps.set(ps.indexOf(old), new NotePitch(midi, spellingOrNull, old.tieNext(), old.gliss()));
        } else {
            ps = without(c.pitches(), ref.midi());
            if (!c.contains(midi)) {
                ps = insertSorted(ps, new NotePitch(midi, spellingOrNull, old.tieNext(), old.gliss()));
            }
        }
        events.set(idx, withPitches(c, ps));
        return new Moved(withVoiceEvents(s, ref.part(), ref.voice(), -1, events), ref.withMidi(midi));
    }

    /** 按半音移动（见 {@link #moveChromatic}）。 */
    public static Score transposeChromatic(Score s, NoteRef ref, int semitones) {
        return moveChromatic(s, ref, semitones).score();
    }

    /**
     * 按半音移动。目标音是该处调号的调内音 → 拼写自动（null）；否则向上用升号一侧、向下用降号一侧的写法
     * （白键音一律本位）。
     */
    public static Moved moveChromatic(Score s, NoteRef ref, int semitones) {
        noteEventIndex(s, ref);
        if (semitones == 0) return new Moved(s, ref);
        long target = (long) ref.midi() + semitones;
        checkMidi(target);
        int t = (int) target;
        int fifths = s.keySigs().fifthsAt(ref.tick());
        Spelling sp = inKey(t, fifths) ? null : (semitones > 0 ? sharpSide(t) : flatSide(t));
        return movePitch(s, ref, t, sp);
    }

    /** 按谱表位置（调内音）移动（见 {@link #moveDiatonic}）。 */
    public static Score transposeDiatonic(Score s, NoteRef ref, int steps) {
        return moveDiatonic(s, ref, steps).score();
    }

    /**
     * 按谱表位置移动 steps 格（线/间），落点按该音起点处的调号取音（G 大调里移到 F 线得 ♯F），拼写自动。
     * 起点按音的拼写算位置（没存拼写则按调号自动拼写）。
     */
    public static Moved moveDiatonic(Score s, NoteRef ref, int steps) {
        int idx = noteEventIndex(s, ref);
        if (steps == 0) return new Moved(s, ref);
        int fifths = s.keySigs().fifthsAt(ref.tick());
        NotePitch old = pitchOf((ChordEvent) events(s, ref.part(), ref.voice()).get(idx), ref.midi());
        Spelling sp = old.spelling() != null ? old.spelling() : Spelling.auto(ref.midi(), fifths);
        long step = (long) StaffPitch.diatonicStep(sp, ref.midi()) + steps;
        // 0..127 约对应自然音级 -7..75；先粗筛防止溢出，再精确检查
        if (step < -20 || step > 100) throw new EditException(ERR_PITCH_OUT_OF_RANGE, step);
        int target = StaffPitch.midiAt((int) step - Clef.TREBLE.bottomLineStep(), Clef.TREBLE, fifths);
        checkMidi(target);
        return movePitch(s, ref, target, null);
    }

    /** 按八度移动（见 {@link #moveOctave}）。 */
    public static Score transposeOctave(Score s, NoteRef ref, int octaves) {
        return moveOctave(s, ref, octaves).score();
    }

    /** 按八度移动，保留拼写。 */
    public static Moved moveOctave(Score s, NoteRef ref, int octaves) {
        int idx = noteEventIndex(s, ref);
        if (octaves == 0) return new Moved(s, ref);
        long target = (long) ref.midi() + 12L * octaves;
        checkMidi(target);
        NotePitch old = pitchOf((ChordEvent) events(s, ref.part(), ref.voice()).get(idx), ref.midi());
        return movePitch(s, ref, (int) target, old.spelling());
    }

    /**
     * 改事件时长（和弦或显式休止）。变长时按覆盖规则清掉后面起点落在新区间内的事件；变短留下空隙。
     * 结果不带 notated / tuplet 提示。三连音里的音不能单独改（{@code in_triplet}）。
     */
    public static Score setDuration(Score s, EventRef ref, NotatedValue value) {
        int idx = eventIndex(s, ref);
        int dur = durationOf(value);
        checkSpan(ref.tick(), dur);
        List<Event> events = new ArrayList<>(events(s, ref.part(), ref.voice()));
        Event e = events.remove(idx);
        if (e.tuplet() != null) throw new EditException(ERR_IN_TRIPLET);
        if (dur > e.duration()) events = clear(events, e.tick(), e.tick() + dur);
        insertEvent(events, resize(e, dur));
        return withVoiceEvents(s, ref.part(), ref.voice(), -1, events);
    }

    // ======================================================================
    // 声部
    // ======================================================================

    /** 在 index（0..声部数）处插入声部；插入后的乐谱必须合法，否则 {@code invalid_part}。 */
    public static Score addPart(Score s, int index, Part part) {
        Objects.requireNonNull(part, "part");
        if (index < 0 || index > s.parts().size()) throw new EditException(ERR_PART_OUT_OF_RANGE, index);
        List<Part> ps = new ArrayList<>(s.parts());
        ps.add(index, part);
        Score r = withParts(s, ps);
        if (!r.validate().isEmpty()) throw new EditException(ERR_INVALID_PART);
        return r;
    }

    /** 删除声部；不能删最后一个（{@code last_part}）。 */
    public static Score removePart(Score s, int part) {
        part(s, part);
        if (s.parts().size() <= 1) throw new EditException(ERR_LAST_PART);
        List<Part> ps = new ArrayList<>(s.parts());
        ps.remove(part);
        return withParts(s, ps);
    }

    /** 把第 from 个声部移到第 to 个位置（其余顺延）。 */
    public static Score movePart(Score s, int from, int to) {
        part(s, from);
        part(s, to);
        if (from == to) return s;
        List<Part> ps = new ArrayList<>(s.parts());
        ps.add(to, ps.remove(from));
        return withParts(s, ps);
    }

    /** 改名（null 按空串）。 */
    public static Score renamePart(Score s, int part, String name) {
        Part p = part(s, part);
        String n = name == null ? "" : name;
        if (n.equals(p.name())) return s;
        return withPart(s, part, new Part(n, p.defaultInstrument(), p.staffType(), p.voices(), p.dynamics(), p.hairpins()));
    }

    /** 改乐器（Music Maker 乐器编号，≥ 0）。 */
    public static Score setInstrument(Score s, int part, int instrumentId) {
        Part p = part(s, part);
        if (instrumentId < 0) throw new EditException(ERR_INSTRUMENT_OUT_OF_RANGE, instrumentId);
        if (instrumentId == p.defaultInstrument()) return s;
        return withPart(s, part, new Part(p.name(), instrumentId, p.staffType(), p.voices(), p.dynamics(), p.hairpins()));
    }

    /** 中央 C：数“音在哪边多”时用的分界（这个音高和它以上的算上边）。 */
    public static final int GRAND_SPLIT_MIDI = LegacyConverter.MIDDLE_C;

    /**
     * 改谱表类型（决策 #51、#52）。谱表表示的是这些音的角色（哪只手、哪条线、哪种乐器），不是音有多高。
     *
     * <p>能不能改见 {@link ScoreQuery#staffTypeBlock}：高音谱表随时可以（偏低的音用加线）；低音谱表只有中央 C 以下的音
     * 不比以上的少时可以；两行随时可以。不能改时抛出那里给的原因。</p>
     *
     * <p>高音 ↔ 低音：只换谱号，音高不变。</p>
     *
     * <p>单行 → 两行：不按音高逐个音分，按层分（{@link StaffSplitter}）。这个声部所有旋律线的音合起来看：分得出
     * “主旋律那一层”和“低音区的和声那一层”时，前者写在上行、后者写在下行；只有一层时（单独一条旋律，再低也是；
     * 一只手的和弦；平行三度、六度）一个音都不挪，全留在原来那一行（高音谱表 → 上行，低音谱表 → 下行），另一行空着。
     * 一个和弦两层的音都有时拆成两个和弦（起点、时长、力度、连音标记相同）。延音线连着的音总在同一行；
     * 一组连音两边都有音时两边各留完整的一组（没有音的位置是组里的休止），只有一边有音时另一边不留；
     * 别的显式休止跟着它前面那个音所在的一行（前面没有音时在原来那一行）。</p>
     *
     * <p>两行 → 单行：两行的音合到一行（{@link #mergeStaves}）。上、下行的旋律线按顺序一对一对地合：两条不同时响，或者
     * 同时响的地方起点、时长都相同（合成一个和弦）时合成一条；合不成时两条都留在这一行上。</p>
     *
     * 改动后空的旋律线一律去掉（放音符时会按需新建）。
     */
    public static Score setStaffType(Score s, int part, StaffType type) {
        Objects.requireNonNull(type, "type");
        Part p = part(s, part);
        StaffType from = p.staffType();
        if (from == type) return s;
        String block = ScoreQuery.staffTypeBlock(p, type);
        if (block != null) throw new EditException(block);
        List<Voice> vs = new ArrayList<>();
        if (type == StaffType.GRAND) {
            boolean lowerHome = from == StaffType.SINGLE_BASS;
            StaffSplitter.Layers layers = StaffSplitter.layers(p.voices()); // null = 只有一层
            for (int i = 0; i < p.voices().size(); i++) {
                int voice = i;
                List<Event> upper = new ArrayList<>();
                List<Event> lower = new ArrayList<>();
                splitAcrossStaves(p.voices().get(i).events(),
                        (event, midi) -> layers == null ? lowerHome : layers.isLower(voice, event, midi), lowerHome, upper, lower);
                vs.add(new Voice(0, upper));
                vs.add(new Voice(1, lower));
            }
        } else if (from == StaffType.GRAND) {
            vs.addAll(mergeStaves(p)); // 合不进去的情况 staffTypeBlock 已经挡掉了
        } else {
            vs.addAll(p.voices());
        }
        vs.removeIf(v -> v.events().isEmpty());
        return withPart(s, part, new Part(p.name(), p.defaultInstrument(), type, vs, p.dynamics(), p.hairpins()));
    }

    // ---- 单行 → 两行

    /** 一条旋律线里第 event 个事件的音高 midi 这个音去不去下行。 */
    interface GoesDown {
        boolean test(int event, int midi);
    }

    /**
     * 把一条旋律线的事件分到上、下两行（规则见 {@link #setStaffType}）。
     *
     * @param down      每个音去哪一行
     * @param lowerHome 这条旋律线原来在低音谱表上：开头没有音可跟的休止留在下行；false = 留在上行
     */
    static void splitAcrossStaves(List<Event> events, GoesDown down, boolean lowerHome, List<Event> upper, List<Event> lower) {
        int n = events.size();
        // 每个事件里哪些音去上行、哪些去下行
        List<List<NotePitch>> hi = new ArrayList<>(n);
        List<List<NotePitch>> lo = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            List<NotePitch> h = new ArrayList<>();
            List<NotePitch> l = new ArrayList<>();
            if (events.get(i) instanceof ChordEvent c) {
                for (NotePitch np : c.pitches()) {
                    (down.test(i, np.midi()) ? l : h).add(np);
                }
            }
            hi.add(h);
            lo.add(l);
        }
        boolean restGoesDown = lowerHome; // 普通的显式休止跟着它前面那个音所在的一行
        for (int i = 0; i < n; i++) {
            Triplets.Group g = Triplets.groupOf(events, i);
            int last = g == null ? i : g.last();
            // 这一个事件（连音的话是这一整组）上、下两边各有没有音
            boolean up = false;
            boolean below = false;
            for (int k = i; k <= last; k++) {
                up |= !hi.get(k).isEmpty();
                below |= !lo.get(k).isEmpty();
            }
            if (!up && !below) {
                for (int k = i; k <= last; k++) (restGoesDown ? lower : upper).add(events.get(k));
            } else {
                for (int k = i; k <= last; k++) {
                    Event e = events.get(k);
                    // 单个音：有音的那边才有它。连音：这一组留在哪边，这个位置在那边就得有东西，没有音就是组里的休止
                    if (up && (g != null || !hi.get(k).isEmpty())) upper.add(keeping(e, hi.get(k)));
                    if (below && (g != null || !lo.get(k).isEmpty())) lower.add(keeping(e, lo.get(k)));
                }
                restGoesDown = !up;
            }
            i = last;
        }
    }

    /** 这些事件里中央 C 及以上的音有几个（[0]）、以下的有几个（[1]）；和弦里每个音都算。 */
    static int[] sides(List<Event> events) {
        int[] n = new int[2];
        for (Event e : events) {
            if (!(e instanceof ChordEvent c)) continue;
            for (NotePitch np : c.pitches()) n[np.midi() >= GRAND_SPLIT_MIDI ? 0 : 1]++;
        }
        return n;
    }

    /** 事件 e 只留下 ps 这几个音的样子：一个都不留就是同样长、同样连音标记的休止。 */
    private static Event keeping(Event e, List<NotePitch> ps) {
        if (!(e instanceof ChordEvent c)) return e;
        if (ps.isEmpty()) return new RestEvent(c.tick(), c.duration(), c.tuplet(), c.notated());
        return ps.size() == c.pitches().size() ? c : withPitches(c, ps);
    }

    // ---- 两行 → 单行

    /**
     * 两行的旋律线合到一行（规则见 {@link #setStaffType}）：上行第 i 条和下行第 i 条一对一对地合，合得成一条就合，
     * 合不成两条都留着（上行的在前）。合完超过每行的上限（{@link Part#MAX_VOICES_PER_STAFF}）时返回 null。
     */
    static List<Voice> mergeStaves(Part p) {
        List<List<Event>> up = new ArrayList<>();
        List<List<Event>> down = new ArrayList<>();
        for (Voice v : p.voices()) {
            if (!v.events().isEmpty()) (v.staff() == 0 ? up : down).add(v.events());
        }
        List<Voice> out = new ArrayList<>();
        for (int i = 0; i < Math.max(up.size(), down.size()); i++) {
            List<Event> a = i < up.size() ? up.get(i) : null;
            List<Event> b = i < down.size() ? down.get(i) : null;
            List<Event> one = a == null ? b : b == null ? a : mergeLines(a, b);
            if (one != null) {
                out.add(new Voice(0, one));
            } else {
                out.add(new Voice(0, a));
                out.add(new Voice(0, b));
            }
        }
        return out.size() > Part.MAX_VOICES_PER_STAFF ? null : out;
    }

    /** 旋律线上不能拆开的一块：一个普通事件，或者一整组连音。 */
    private record Unit(List<Event> events, int start, int end, boolean group) {
        boolean plainRest() {
            return !group && events.get(0) instanceof RestEvent;
        }
    }

    private static List<Unit> units(List<Event> events) {
        List<Unit> out = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            Triplets.Group g = Triplets.groupOf(events, i);
            int last = g == null ? i : g.last();
            out.add(new Unit(events.subList(i, last + 1), events.get(i).tick(), events.get(last).endTick(), g != null));
            i = last;
        }
        return out;
    }

    /**
     * 把两条旋律线合成一条。同一时间两条都有东西时，只有起点、时长（连音的话是整组的每个位置）都相同才合得成，
     * 合成一个和弦；普通的显式休止碰上别的东西就让位（空隙本来就是休止）。合不成时返回 null。
     * a 里的连音编号不变；b 里单独留下的一组连音，编号和别的撞了就换一个新的。
     */
    static List<Event> mergeLines(List<Event> a, List<Event> b) {
        List<Unit> ua = units(a);
        List<Unit> ub = units(b);
        Set<Integer> taken = new HashSet<>();
        int fresh = 0;
        for (Event e : a) {
            if (e.tuplet() != null) {
                taken.add(e.tuplet().groupId());
                fresh = Math.max(fresh, e.tuplet().groupId() + 1);
            }
        }
        for (Event e : b) {
            if (e.tuplet() != null) fresh = Math.max(fresh, e.tuplet().groupId() + 1);
        }
        List<Event> out = new ArrayList<>(a.size() + b.size());
        int i = 0;
        int j = 0;
        while (i < ua.size() || j < ub.size()) {
            Unit x = i < ua.size() ? ua.get(i) : null;
            Unit y = j < ub.size() ? ub.get(j) : null;
            if (y == null || (x != null && x.end() <= y.start())) {
                out.addAll(x.events());
                i++;
            } else if (x == null || y.end() <= x.start()) {
                Tuplet t = y.group() ? y.events().get(0).tuplet() : null;
                if (t != null && !taken.add(t.groupId())) {
                    Tuplet renamed = new Tuplet(t.actual(), t.normal(), fresh++);
                    taken.add(renamed.groupId());
                    for (Event e : y.events()) out.add(withTuplet(e, renamed));
                } else {
                    out.addAll(y.events());
                }
                j++;
            } else if (x.plainRest()) {
                i++;
            } else if (y.plainRest()) {
                j++;
            } else {
                List<Event> joined = joinUnits(x, y);
                if (joined == null) return null;
                out.addAll(joined);
                i++;
                j++;
            }
        }
        return normalizeTies(out);
    }

    /** 时间上重叠的两块合成一块；形状不一样（起点、时长、是不是连音、连音的比例）时 null。 */
    private static List<Event> joinUnits(Unit x, Unit y) {
        if (x.group() != y.group() || x.events().size() != y.events().size()) return null;
        List<Event> out = new ArrayList<>(x.events().size());
        for (int k = 0; k < x.events().size(); k++) {
            Event a = x.events().get(k);
            Event b = y.events().get(k);
            if (a.tick() != b.tick() || a.duration() != b.duration()) return null;
            Tuplet ta = a.tuplet();
            Tuplet tb = b.tuplet();
            if (ta != null && (tb == null || ta.actual() != tb.actual() || ta.normal() != tb.normal())) return null;
            out.add(joinEvents(a, b));
        }
        return out;
    }

    /** 起点、时长相同的两个事件合成一个（连音标记用 a 的）：两个和弦的音并在一起，力度取大的；休止让给和弦。 */
    private static Event joinEvents(Event a, Event b) {
        if (!(b instanceof ChordEvent cb)) return a;
        if (!(a instanceof ChordEvent ca)) {
            return new ChordEvent(cb.tick(), cb.duration(), cb.pitches(), cb.velocity(), a.tuplet(), cb.notated());
        }
        List<NotePitch> ps = new ArrayList<>(ca.pitches());
        for (NotePitch np : cb.pitches()) {
            int at = -1;
            for (int k = 0; k < ps.size(); k++) {
                if (ps.get(k).midi() == np.midi()) at = k;
            }
            if (at < 0) ps = insertSorted(ps, np);
            else if (np.tieNext() && !ps.get(at).tieNext()) ps.set(at, ps.get(at).withTie(true));
        }
        return new ChordEvent(ca.tick(), ca.duration(), ps, Math.max(ca.velocity(), cb.velocity()), ca.tuplet(),
                ca.notated() != null ? ca.notated() : cb.notated());
    }

    private static Event withTuplet(Event e, Tuplet t) {
        if (e instanceof ChordEvent c) return new ChordEvent(c.tick(), c.duration(), c.pitches(), c.velocity(), t, c.notated());
        return new RestEvent(e.tick(), e.duration(), t, e.notated());
    }

    // ======================================================================
    // 全曲设置（第一版全曲一个值）
    // ======================================================================

    /** 全曲调号 −7..7；音符保持 MIDI 音高（已存的拼写不变）。 */
    public static Score setKey(Score s, int fifths) {
        if (fifths < -7 || fifths > 7) throw new EditException(ERR_KEY_OUT_OF_RANGE, fifths);
        List<KeySigMap.Change> cs = s.keySigs().changes();
        boolean same = cs.stream().allMatch(c -> c.fifths() == fifths)
                && (cs.isEmpty() ? fifths == 0 : cs.get(0).tick() == 0 || fifths == 0);
        if (same) return s;
        KeySigMap k = fifths == 0 ? KeySigMap.C_MAJOR : new KeySigMap(List.of(new KeySigMap.Change(0, fifths)));
        return new Score(s.meta(), s.tempo(), s.timeSigs(), k, s.parts());
    }

    /** 全曲拍号：分子 1..12，分母 2/4/8/16。事件用绝对 tick，其余不变。 */
    public static Score setTimeSignature(Score s, int num, int den) {
        if (num < 1 || num > 12 || !(den == 2 || den == 4 || den == 8 || den == 16)) {
            throw new EditException(ERR_TIME_SIG_INVALID, num, den);
        }
        TimeSigMap old = s.timeSigs();
        TimeSigMap.Change first = new TimeSigMap.Change(0, num, den);
        // 弱起长度保持不变，但必须仍短于新拍号的一个小节
        if (old.pickupTicks() >= first.measureTicks()) throw new EditException(ERR_PICKUP_INVALID, old.pickupTicks());
        TimeSigMap t = new TimeSigMap(List.of(first), old.pickupTicks());
        if (t.equals(old)) return s;
        if (Triplets.crossesBar(s, t)) throw new EditException(ERR_TRIPLET_CROSSES_BAR);
        return new Score(s.meta(), s.tempo(), t, s.keySigs(), s.parts());
    }

    /**
     * 设置弱起小节长度（tick；0 = 没有弱起；必须短于第一个拍号的一个小节）。
     *
     * <p>音符保持在相对"第一个整小节"的音乐位置上不变：所有事件、速度/调号变化、力度记号和渐强渐弱的 tick
     * 一起平移 {@code 新长度 − 旧长度}（第 0 tick 处的初始速度/调号留在 0）。缩短弱起会让某个事件的起点落到
     * tick 0 之前时拒绝（{@code pickup_notes_before_start}），乐谱不变。
     */
    public static Score setPickup(Score s, int pickupTicks) {
        TimeSigMap ts = s.timeSigs();
        int full = ts.changes().get(0).measureTicks();
        if (pickupTicks < 0 || pickupTicks >= full) throw new EditException(ERR_PICKUP_INVALID, pickupTicks);
        int delta = pickupTicks - ts.pickupTicks();
        if (delta == 0) return s;
        List<Part> ps = new ArrayList<>(s.parts().size());
        for (Part p : s.parts()) {
            List<Voice> vs = new ArrayList<>(p.voices().size());
            for (Voice v : p.voices()) {
                List<Event> es = new ArrayList<>(v.events().size());
                for (Event e : v.events()) {
                    long t = (long) e.tick() + delta;
                    if (t < 0) throw new EditException(ERR_PICKUP_NOTES_BEFORE_START, e.tick());
                    if (t + e.duration() > Integer.MAX_VALUE) throw new EditException(ERR_TICK_OUT_OF_RANGE, e.tick());
                    es.add(shifted(e, (int) t));
                }
                vs.add(new Voice(v.staff(), es));
            }
            List<DynamicMark> dyn = new ArrayList<>();
            for (DynamicMark d : p.dynamics()) dyn.add(new DynamicMark(Math.max(0, d.tick() + delta), d.level()));
            List<Hairpin> hp = new ArrayList<>();
            for (Hairpin h : p.hairpins()) {
                int end = h.endTick() + delta;
                if (end <= 0) continue;
                hp.add(new Hairpin(Math.max(0, h.tick() + delta), end, h.crescendo()));
            }
            ps.add(new Part(p.name(), p.defaultInstrument(), p.staffType(), vs, dyn, hp));
        }
        return new Score(s.meta(), shiftTempo(s.tempo(), delta), ts.withPickup(pickupTicks), shiftKeys(s.keySigs(), delta), ps);
    }

    private static Event shifted(Event e, int tick) {
        if (e instanceof ChordEvent c) return new ChordEvent(tick, c.duration(), c.pitches(), c.velocity(), c.tuplet(), c.notated());
        return new RestEvent(tick, e.duration(), e.tuplet(), e.notated());
    }

    /** 速度表整体后移 delta；delta &lt; 0 时落到 tick 0 之前的变化合并成 tick 0 处的初始速度。 */
    private static TempoMap shiftTempo(TempoMap t, int delta) {
        if (t.points().isEmpty() && t.ramps().isEmpty()) return t;
        TempoMap.Builder b = TempoMap.builder();
        boolean zero = false;
        for (TempoMap.Point p : t.points()) {
            int nt = p.tick() + delta;
            if (p.tick() == 0 && delta > 0) nt = 0;           // 初始速度留在 0
            if (nt < 0) continue;
            b.point(nt, p.bpm100());
            zero |= nt == 0;
        }
        for (TempoMap.Ramp r : t.ramps()) {
            int nt = r.tick() + delta, ne = r.endTick() + delta;
            if (nt < 0) continue;
            b.ramp(nt, ne, r.bpm0x100(), r.bpm1x100());
            zero |= nt == 0;
        }
        if (delta < 0 && !zero) {
            // 被挤到 0 之前的变化：新的第 0 tick 处的速度 = 原来 -delta 处的速度
            b.point(0, (int) Math.max(1, Math.round(t.bpmAt(-delta) * 100)));
        }
        return b.build();
    }

    /** 调号表整体后移；初始调号（tick 0）留在 0，delta &lt; 0 时落到 0 之前的变化合并成 tick 0 处的调号。 */
    private static KeySigMap shiftKeys(KeySigMap k, int delta) {
        if (k.changes().isEmpty()) return k;
        List<KeySigMap.Change> out = new ArrayList<>();
        int initial = 0;
        boolean hasInitial = false;
        for (KeySigMap.Change c : k.changes()) {
            int nt = c.tick() == 0 && delta > 0 ? 0 : c.tick() + delta;
            if (nt <= 0) {
                initial = c.fifths();
                hasInitial = true;
            } else {
                out.add(new KeySigMap.Change(nt, c.fifths()));
            }
        }
        if (hasInitial) out.add(0, new KeySigMap.Change(0, initial));
        return new KeySigMap(out);
    }

    /** 全曲恒定速度（bpm × 100，2000..30000）。 */
    public static Score setTempo(Score s, int bpm100) {
        if (bpm100 < MIN_BPM100 || bpm100 > MAX_BPM100) throw new EditException(ERR_TEMPO_OUT_OF_RANGE, bpm100);
        if (s.tempo().isConstant() && s.tempo().initialBpm100() == bpm100) return s;
        return new Score(s.meta(), TempoMap.constant(bpm100), s.timeSigs(), s.keySigs(), s.parts());
    }

    /** 标题（null 按空串）；版本号不动（由服务端保存时 +1）。 */
    public static Score setTitle(Score s, String title) {
        String t = title == null ? "" : title;
        if (t.equals(s.meta().title())) return s;
        ScoreMeta m = s.meta();
        return new Score(new ScoreMeta(t, m.author(), m.version()), s.tempo(), s.timeSigs(), s.keySigs(), s.parts());
    }

    // ======================================================================
    // 内部工具
    // ======================================================================

    static Part part(Score s, int part) {
        if (part < 0 || part >= s.parts().size()) throw new EditException(ERR_PART_OUT_OF_RANGE, part);
        return s.parts().get(part);
    }

    private static void checkStaff(Part p, int staff) {
        if (staff < 0 || staff >= p.staffType().staffCount()) throw new EditException(ERR_STAFF_OUT_OF_RANGE, staff);
    }

    private static int durationOf(NotatedValue value) {
        int d = value == null ? -1 : value.nominalTicks();
        if (d <= 0) throw new EditException(ERR_BAD_DURATION);
        return d;
    }

    /** tick ≥ 0 且 tick + 时长不溢出。 */
    static void checkSpan(int tick, int dur) {
        if (tick < 0 || (long) tick + dur > Integer.MAX_VALUE) throw new EditException(ERR_TICK_OUT_OF_RANGE, tick);
    }

    static void checkMidi(long midi) {
        if (midi < 0 || midi > 127) throw new EditException(ERR_PITCH_OUT_OF_RANGE, midi);
    }

    private static void checkSpelling(Spelling sp, int midi) {
        if (sp != null && !sp.matches(midi)) throw new EditException(ERR_SPELLING_MISMATCH, midi);
    }

    private static List<Event> events(Score s, int part, int voice) {
        return s.parts().get(part).voices().get(voice).events();
    }

    private static int eventIndex(Score s, EventRef ref) {
        int i = ScoreQuery.indexStartingAt(s, ref.part(), ref.voice(), ref.tick());
        if (i < 0) throw new EditException(ERR_EVENT_NOT_FOUND);
        return i;
    }

    private static int noteEventIndex(Score s, NoteRef ref) {
        int i = ScoreQuery.indexStartingAt(s, ref.part(), ref.voice(), ref.tick());
        if (i < 0 || !(events(s, ref.part(), ref.voice()).get(i) instanceof ChordEvent c) || !c.contains(ref.midi())) {
            throw new EditException(ERR_NOTE_NOT_FOUND);
        }
        return i;
    }

    private static int indexStartingAt(List<Event> events, int tick) {
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).tick() == tick) return i;
        }
        return -1;
    }

    private static NotePitch pitchOf(ChordEvent c, int midi) {
        for (NotePitch p : c.pitches()) {
            if (p.midi() == midi) return p;
        }
        throw new IllegalStateException("pitch " + midi + " not in chord");
    }

    private static List<NotePitch> without(List<NotePitch> ps, int midi) {
        List<NotePitch> out = new ArrayList<>(ps.size());
        for (NotePitch p : ps) {
            if (p.midi() != midi) out.add(p);
        }
        return out;
    }

    /** 插到第一个更高的音之前（已有顺序不动）。 */
    static List<NotePitch> insertSorted(List<NotePitch> ps, NotePitch np) {
        List<NotePitch> out = new ArrayList<>(ps);
        int i = 0;
        while (i < out.size() && out.get(i).midi() < np.midi()) i++;
        out.add(i, np);
        return out;
    }

    private static ChordEvent withPitches(ChordEvent c, List<NotePitch> ps) {
        return new ChordEvent(c.tick(), c.duration(), ps, c.velocity(), c.tuplet(), c.notated());
    }

    /** 新时长，去掉 notated / tuplet 提示。 */
    private static Event resize(Event e, int dur) {
        if (e instanceof ChordEvent c) return new ChordEvent(c.tick(), dur, c.pitches(), c.velocity(), null, null);
        return new RestEvent(e.tick(), dur, null, null);
    }

    /** 覆盖规则清出 [a, b)：更早开始伸进来的截短到 a；起点在区间内的整个删除；碰到的三连音整组删除。 */
    static List<Event> clear(List<Event> events, int a, int b) {
        Set<Integer> tuplets = new HashSet<>();
        for (Event e : events) {
            if (e.tuplet() != null && e.tick() < b && e.endTick() > a) tuplets.add(e.tuplet().groupId());
        }
        List<Event> out = new ArrayList<>(events.size());
        for (Event e : events) {
            if (e.tuplet() != null && tuplets.contains(e.tuplet().groupId())) continue;
            if (e.tick() < a) {
                out.add(e.endTick() > a ? resize(e, a - e.tick()) : e);
            } else if (e.tick() >= b) {
                out.add(e);
            }
        }
        return out;
    }

    /** 按起点插入（调用方保证不重叠）。 */
    static void insertEvent(List<Event> events, Event e) {
        int i = 0;
        while (i < events.size() && events.get(i).tick() < e.tick()) i++;
        events.add(i, e);
    }

    /** 去掉后面没有紧接同音高的延音线。 */
    private static List<Event> normalizeTies(List<Event> events) {
        List<Event> out = new ArrayList<>(events);
        for (int i = 0; i < out.size(); i++) {
            if (!(out.get(i) instanceof ChordEvent c)) continue;
            Event next = i + 1 < out.size() ? out.get(i + 1) : null;
            boolean changed = false;
            List<NotePitch> ps = new ArrayList<>(c.pitches());
            for (int k = 0; k < ps.size(); k++) {
                NotePitch p = ps.get(k);
                if (p.tieNext() && !(next instanceof ChordEvent nc && nc.tick() == c.endTick() && nc.contains(p.midi()))) {
                    ps.set(k, p.withTie(false));
                    changed = true;
                }
            }
            if (changed) out.set(i, withPitches(c, ps));
        }
        return out;
    }

    /**
     * 用新事件表替换旋律线 voice（-1 = 在末尾新建一条 staff 行的旋律线）；顺带整理延音线。
     * 事件表与原来相同时返回原乐谱。
     */
    static Score withVoiceEvents(Score s, int part, int voice, int staff, List<Event> events) {
        Part p = s.parts().get(part);
        List<Event> ev = normalizeTies(events);
        List<Voice> vs = new ArrayList<>(p.voices());
        if (voice < 0) {
            vs.add(new Voice(staff, ev));
        } else {
            Voice old = vs.get(voice);
            if (old.events().equals(ev)) return s;
            vs.set(voice, new Voice(old.staff(), ev));
        }
        return withPart(s, part, new Part(p.name(), p.defaultInstrument(), p.staffType(), vs, p.dynamics(), p.hairpins()));
    }

    private static Score withPart(Score s, int index, Part p) {
        List<Part> ps = new ArrayList<>(s.parts());
        ps.set(index, p);
        return withParts(s, ps);
    }

    private static Score withParts(Score s, List<Part> ps) {
        return new Score(s.meta(), s.tempo(), s.timeSigs(), s.keySigs(), ps);
    }

    /** 是否是该调号的调内音（音级属于该大调的七个音级）。 */
    static boolean inKey(int midi, int fifths) {
        KeySignature k = new KeySignature(fifths);
        int pc = Math.floorMod(midi, 12);
        for (int step = 0; step < 7; step++) {
            if (new Spelling(step, k.alterOf(step)).pitchClass() == pc) return true;
        }
        return false;
    }

    private static final int[] SHARP_STEP = {0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6};
    private static final int[] FLAT_STEP = {0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6};
    private static final int[] WHITE_PC = {0, 2, 4, 5, 7, 9, 11};

    /** 升号一侧的写法：白键本位，黑键 = 下方字母 + ♯。 */
    static Spelling sharpSide(int midi) {
        int pc = Math.floorMod(midi, 12);
        int step = SHARP_STEP[pc];
        return new Spelling(step, pc - WHITE_PC[step]);
    }

    /** 降号一侧的写法：白键本位，黑键 = 上方字母 + ♭。 */
    static Spelling flatSide(int midi) {
        int pc = Math.floorMod(midi, 12);
        int step = FLAT_STEP[pc];
        return new Spelling(step, pc - WHITE_PC[step]);
    }
}
