package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

/**
 * 对多个音的整体操作（选择模式用）：同 {@link ScoreOps} 一样是纯函数，要么全部做到，要么抛 {@link EditException}
 * （原乐谱不变）。没有改动时返回原对象本身。
 *
 * <ul>
 *   <li>移音高（半音 / 八度 / 调内）：每个音按 {@link ScoreOps} 的单音规则移动；同一和弦里的几个选中音不会互相"吞掉"
 *       （向上移时从高音往低音依次移，向下移时反过来）。移到和弦里已有的未选中音上时并入它（单音规则）。</li>
 *   <li>删除：删掉所有指定的音。</li>
 *   <li>改时长：按起点从前往后逐个改；前面的事件变长时按覆盖规则删掉了后面的选中事件，那个事件就不再改。</li>
 *   <li>复制 / 粘贴：{@link Clip} 记下各事件相对第一个音的起点、谱表、时长、选中的音（含拼写、滑音；延音线只在
 *       后继同音也被复制时保留）。粘贴按放音符的覆盖规则写到当前声部（谱表夹到声部的谱表数以内），不带记谱提示。
 *       三连音总是整组复制：片段从组的起点算起，没选中的位置粘贴成休止；贴到会跨小节线的地方时拒绝。</li>
 * </ul>
 */
public final class GroupOps {
    /** 移动的结果：新乐谱 + 各音的新位置（去重，按原顺序）。 */
    public record MovedAll(Score score, List<NoteRef> refs) {
        public MovedAll {
            refs = List.copyOf(refs);
        }
    }

    /** 改时长的结果：新乐谱 + 实际改了的事件。 */
    public record Resized(Score score, List<EventRef> events) {
        public Resized {
            events = List.copyOf(events);
        }
    }

    /** 粘贴的结果：新乐谱 + 粘贴出的各音 + 粘贴区间的终点 tick（= 起点 + 片段长度）。 */
    public record Pasted(Score score, List<NoteRef> refs, int endTick) {
        public Pasted {
            refs = List.copyOf(refs);
        }
    }

    /**
     * 复制下来的一段音（与声部无关）。
     *
     * @param length 片段长度（第一个音的起点到最后一个音的终点；三连音算整组）
     * @param items  各事件，按 (offset, staff) 排序
     */
    public record Clip(int length, List<Item> items) {
        public Clip {
            items = List.copyOf(items);
        }

        /**
         * 片段里的一个事件。
         *
         * @param staff    原来所在的谱表（0 = 上 / 唯一一行，1 = 大谱表下行）
         * @param offset   相对片段起点的 tick
         * @param duration 时长 tick
         * @param pitches  选中的音（音高升序）
         * @param velocity 力度
         * @param triplet  在三连音里的位置（也是相对片段起点）；不是三连音时 null
         */
        public record Item(int staff, int offset, int duration, List<NotePitch> pitches, int velocity, Triplets.Slot triplet) {
            public Item {
                pitches = List.copyOf(pitches);
            }

            public Item(int staff, int offset, int duration, List<NotePitch> pitches, int velocity) {
                this(staff, offset, duration, pitches, velocity, null);
            }
        }

        public boolean isEmpty() {
            return items.isEmpty();
        }

        /** 片段里音的个数（和弦每个音各算一个）。 */
        public int noteCount() {
            int n = 0;
            for (Item it : items) n += it.pitches().size();
            return n;
        }
    }

    private GroupOps() {
    }

    // ======================================================================
    // 移音高
    // ======================================================================

    /** 所有音按半音移动（规则同 {@link ScoreOps#moveChromatic}）。 */
    public static MovedAll moveChromatic(Score s, Collection<NoteRef> refs, int semitones) {
        return moveAll(s, refs, semitones, (sc, r) -> ScoreOps.moveChromatic(sc, r, semitones));
    }

    /** 所有音按八度移动（规则同 {@link ScoreOps#moveOctave}）。 */
    public static MovedAll moveOctave(Score s, Collection<NoteRef> refs, int octaves) {
        return moveAll(s, refs, octaves, (sc, r) -> ScoreOps.moveOctave(sc, r, octaves));
    }

    /** 所有音按谱表位置移动（规则同 {@link ScoreOps#moveDiatonic}）。 */
    public static MovedAll moveDiatonic(Score s, Collection<NoteRef> refs, int steps) {
        return moveAll(s, refs, steps, (sc, r) -> ScoreOps.moveDiatonic(sc, r, steps));
    }

    private static MovedAll moveAll(Score s, Collection<NoteRef> refs, int amount,
                                    BiFunction<Score, NoteRef, ScoreOps.Moved> move) {
        List<NoteRef> list = distinct(refs);
        for (NoteRef r : list) requireNote(s, r);
        if (amount == 0 || list.isEmpty()) return new MovedAll(s, list);
        // 向上移：同一事件里先移高的；向下移：先移低的（移到的位置不会是还没移的选中音）
        Comparator<NoteRef> byEvent = Comparator.comparingInt(NoteRef::part).thenComparingInt(NoteRef::voice)
                .thenComparingInt(NoteRef::tick);
        List<NoteRef> order = new ArrayList<>(list);
        order.sort(amount > 0 ? byEvent.thenComparing(NoteRef::midi, Comparator.reverseOrder())
                : byEvent.thenComparingInt(NoteRef::midi));
        Map<NoteRef, NoteRef> moved = new java.util.HashMap<>();
        Score cur = s;
        for (NoteRef r : order) {
            ScoreOps.Moved m = move.apply(cur, r);
            cur = m.score();
            moved.put(r, m.ref());
        }
        Set<NoteRef> out = new LinkedHashSet<>();
        for (NoteRef r : list) out.add(moved.get(r));
        return new MovedAll(cur, new ArrayList<>(out));
    }

    // ======================================================================
    // 删除、改时长
    // ======================================================================

    /** 删掉所有指定的音（和弦删空则删事件）。有任何一个找不到时抛 {@code note_not_found}。 */
    public static Score removeAll(Score s, Collection<NoteRef> refs) {
        List<NoteRef> list = distinct(refs);
        for (NoteRef r : list) requireNote(s, r);
        Score cur = s;
        for (NoteRef r : list) cur = ScoreOps.removeNote(cur, r);
        return cur;
    }

    /**
     * 把这些事件都改成 value 的时长（规则同 {@link ScoreOps#setDuration}），按 (声部, 旋律线, 起点) 从前往后改；
     * 已被前面变长的事件覆盖掉的不再改。有任何一个开始时就找不到时抛 {@code event_not_found}。
     */
    public static Resized setDuration(Score s, Collection<EventRef> refs, NotatedValue value) {
        List<EventRef> list = new ArrayList<>(new LinkedHashSet<>(refs));
        for (EventRef r : list) {
            if (ScoreQuery.eventStartingAt(s, r.part(), r.voice(), r.tick()) == null) {
                throw new EditException(ScoreOps.ERR_EVENT_NOT_FOUND);
            }
        }
        list.sort(Comparator.comparingInt(EventRef::part).thenComparingInt(EventRef::voice)
                .thenComparingInt(EventRef::tick));
        Score cur = s;
        List<EventRef> done = new ArrayList<>();
        for (EventRef r : list) {
            if (ScoreQuery.eventStartingAt(cur, r.part(), r.voice(), r.tick()) == null) continue;
            cur = ScoreOps.setDuration(cur, r, value);
            done.add(r);
        }
        return new Resized(cur, done);
    }

    // ======================================================================
    // 复制、粘贴
    // ======================================================================

    /**
     * 把这些音复制成片段。所有音须在同一声部（否则 {@code IllegalArgumentException}）；有找不到的抛 {@code note_not_found}。
     * 没有音时返回空片段。
     */
    public static Clip copy(Score s, Collection<NoteRef> refs) {
        List<NoteRef> list = distinct(refs);
        if (list.isEmpty()) return new Clip(0, List.of());
        int part = list.get(0).part();
        for (NoteRef r : list) {
            if (r.part() != part) throw new IllegalArgumentException("notes from more than one part");
            requireNote(s, r);
        }
        // (旋律线, 起点) → 选中的音高
        Map<Long, Set<Integer>> chosen = new TreeMap<>();
        for (NoteRef r : list) {
            chosen.computeIfAbsent(((long) r.voice() << 32) | (r.tick() & 0xFFFFFFFFL), k -> new java.util.HashSet<>())
                    .add(r.midi());
        }
        Part p = s.parts().get(part);
        int start = Integer.MAX_VALUE, end = Integer.MIN_VALUE;
        for (NoteRef r : list) {
            Triplets.Slot slot = slotOf(s, r);
            start = Math.min(start, slot == null ? r.tick() : slot.start());
        }
        List<Clip.Item> items = new ArrayList<>();
        for (Map.Entry<Long, Set<Integer>> en : chosen.entrySet()) {
            int voice = (int) (en.getKey() >>> 32), tick = (int) (long) en.getKey();
            Voice v = p.voices().get(voice);
            int idx = ScoreQuery.indexStartingAt(s, part, voice, tick);
            ChordEvent c = (ChordEvent) v.events().get(idx);
            Event next = idx + 1 < v.events().size() ? v.events().get(idx + 1) : null;
            Set<Integer> nextChosen = next == null ? Set.of()
                    : chosen.getOrDefault(((long) voice << 32) | (next.tick() & 0xFFFFFFFFL), Set.of());
            List<NotePitch> ps = new ArrayList<>();
            for (NotePitch np : c.pitches()) {
                if (!en.getValue().contains(np.midi())) continue;
                boolean tie = np.tieNext() && next != null && next.tick() == c.endTick() && nextChosen.contains(np.midi());
                ps.add(tie == np.tieNext() ? np : np.withTie(false));
            }
            Triplets.Slot slot = Triplets.slotOf(v.events(), idx);
            items.add(new Clip.Item(v.staff(), tick - start, c.duration(), ps, c.velocity(), slot == null ? null : slot.shifted(-start)));
            end = Math.max(end, slot == null ? c.endTick() : slot.end());
        }
        items.sort(Comparator.comparingInt(Clip.Item::offset).thenComparingInt(Clip.Item::staff));
        return new Clip(end - start, items);
    }

    /**
     * 把片段粘贴到 part 声部、从 tick 开始。每个事件写到原谱表（超出该声部谱表数时夹到最后一行）的旋律线上，
     * 按放音符的覆盖规则清出它的时间段；同一谱表上起点、时长都相同的两个事件（例如两行谱表的音夹到一行时）合成一个和弦。
     * 空片段返回原乐谱。
     */
    public static Pasted paste(Score s, int part, int tick, Clip clip) {
        Part p = ScoreOps.part(s, part);
        if (clip.isEmpty()) return new Pasted(s, List.of(), tick);
        ScoreOps.checkSpan(tick, clip.length());
        int staves = p.staffType().staffCount();
        Map<Integer, List<Clip.Item>> byStaff = new TreeMap<>();
        for (Clip.Item it : clip.items()) {
            int st = Math.max(0, Math.min(staves - 1, it.staff()));
            byStaff.computeIfAbsent(st, k -> new ArrayList<>()).add(it);
        }
        Score cur = s;
        for (Map.Entry<Integer, List<Clip.Item>> en : byStaff.entrySet()) {
            int staff = en.getKey();
            Part cp = cur.parts().get(part);
            int vi = ScoreQuery.voiceOfStaff(cp, staff);
            List<Event> events = vi < 0 ? new ArrayList<>() : new ArrayList<>(cp.voices().get(vi).events());
            List<ChordEvent> pasted = new ArrayList<>();
            for (Clip.Item it : en.getValue()) { // 先把每组三连音的时间整个空出来，下面再逐个放
                if (it.triplet() == null) continue;
                Triplets.Slot slot = it.triplet().shifted(tick);
                if (s.timeSigs().measureAt(slot.start()) != s.timeSigs().measureAt(slot.end() - 1)) {
                    throw new EditException(ScoreOps.ERR_TRIPLET_CROSSES_BAR);
                }
                events = ScoreOps.clear(events, slot.start(), slot.end());
            }
            for (Clip.Item it : en.getValue()) {
                int t = tick + it.offset();
                if (it.triplet() != null) {
                    for (NotePitch np : it.pitches()) events = Triplets.put(events, it.triplet().shifted(tick), np, it.velocity());
                    continue;
                }
                ChordEvent same = null;
                for (ChordEvent pe : pasted) {
                    if (pe.tick() == t && pe.duration() == it.duration()) same = pe;
                }
                if (same != null) {
                    List<NotePitch> ps = same.pitches();
                    for (NotePitch np : it.pitches()) {
                        if (!containsMidi(ps, np.midi())) ps = ScoreOps.insertSorted(ps, np);
                    }
                    ChordEvent merged = new ChordEvent(t, it.duration(), ps, same.velocity(), null, null);
                    events.set(events.indexOf(same), merged);
                    pasted.set(pasted.indexOf(same), merged);
                } else {
                    events = ScoreOps.clear(events, t, t + it.duration());
                    ChordEvent e = new ChordEvent(t, it.duration(), it.pitches(), it.velocity(), null, null);
                    ScoreOps.insertEvent(events, e);
                    pasted.add(e);
                }
                // clear 可能截短/删掉了之前粘贴的事件：只留还原样在表里的
                List<Event> ev = events;
                pasted.removeIf(pe -> !ev.contains(pe));
            }
            cur = ScoreOps.withVoiceEvents(cur, part, vi, staff, events);
        }
        // 粘贴出的音（按片段顺序）
        Part np = cur.parts().get(part);
        Set<NoteRef> refs = new LinkedHashSet<>();
        for (Clip.Item it : clip.items()) {
            int staff = Math.max(0, Math.min(staves - 1, it.staff()));
            int vi = ScoreQuery.voiceOfStaff(np, staff);
            for (NotePitch pitch : it.pitches()) {
                NoteRef r = new NoteRef(part, vi, tick + it.offset(), pitch.midi());
                if (vi >= 0 && ScoreQuery.find(cur, r)) refs.add(r);
            }
        }
        return new Pasted(cur, new ArrayList<>(refs), tick + clip.length());
    }

    // ======================================================================
    // 内部
    // ======================================================================

    private static Triplets.Slot slotOf(Score s, NoteRef r) {
        return Triplets.slotOf(s.parts().get(r.part()).voices().get(r.voice()).events(),
                ScoreQuery.indexStartingAt(s, r.part(), r.voice(), r.tick()));
    }

    private static boolean containsMidi(List<NotePitch> ps, int midi) {
        for (NotePitch p : ps) {
            if (p.midi() == midi) return true;
        }
        return false;
    }

    private static List<NoteRef> distinct(Collection<NoteRef> refs) {
        return new ArrayList<>(new LinkedHashSet<>(refs));
    }

    private static void requireNote(Score s, NoteRef r) {
        if (!ScoreQuery.find(s, r)) throw new EditException(ScoreOps.ERR_NOTE_NOT_FOUND);
    }
}
