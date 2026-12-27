package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.List;

/**
 * 只读查询（供界面使用）。下标越界一律返回"没有"（-1 / null / false），不抛异常。
 */
public final class ScoreQuery {
    private ScoreQuery() {
    }

    /** 该谱表的旋律线 = {@code Part.voices} 中第一条 staff 等于该谱表号的旋律线；没有返回 -1。 */
    public static int voiceOfStaff(Part part, int staff) {
        List<Voice> vs = part.voices();
        for (int i = 0; i < vs.size(); i++) {
            if (vs.get(i).staff() == staff) return i;
        }
        return -1;
    }

    /** 覆盖该 tick 的事件（tick ∈ [起点, 终点)）；没有返回 null。 */
    public static Event eventAt(Score score, int part, int voice, int tick) {
        Voice v = voice(score, part, voice);
        if (v == null) return null;
        for (Event e : v.events()) {
            if (e.tick() <= tick && tick < e.endTick()) return e;
        }
        return null;
    }

    /** 起点恰为该 tick 的事件；没有返回 null。 */
    public static Event eventStartingAt(Score score, int part, int voice, int tick) {
        int i = indexStartingAt(score, part, voice, tick);
        return i < 0 ? null : voice(score, part, voice).events().get(i);
    }

    /** 该音是否存在。 */
    public static boolean find(Score score, NoteRef ref) {
        return eventStartingAt(score, ref.part(), ref.voice(), ref.tick()) instanceof ChordEvent c
                && c.contains(ref.midi());
    }

    /** 声部的音符数（所有旋律线所有和弦里的音的个数；和弦的每个音各算一个）。 */
    public static int noteCount(Part part) {
        int n = 0;
        for (Voice v : part.voices()) {
            for (Event e : v.events()) {
                if (e instanceof ChordEvent c) n += c.pitches().size();
            }
        }
        return n;
    }

    /** 该谱表上的所有旋律线都没有事件（含显式休止）。 */
    public static boolean staffIsEmpty(Part part, int staff) {
        for (Voice v : part.voices()) {
            if (v.staff() == staff && !v.events().isEmpty()) return false;
        }
        return true;
    }

    /**
     * 这个声部现在能不能改成 type（决策 #51）：能改（或者已经是）返回 null，不能改返回说明原因的翻译键。
     *
     * <p>高音谱表随时可以：音偏低不等于只能写在低音谱表，用加线就行。低音谱表是给担任低音的声部用的：中央 C 及以上的音
     * 比以下的多时不行（{@link ScoreOps#ERR_STAFF_MOSTLY_HIGH}；和弦里每个音都算，一样多、或者一个音都没有时可以）。
     * 两行随时可以。从两行改成一行，还要两行的旋律线合得进一行（{@link ScoreOps#ERR_STAFF_NOT_EMPTY}）。</p>
     */
    public static String staffTypeBlock(Part part, StaffType type) {
        if (type == part.staffType() || type == StaffType.GRAND) return null;
        if (type == StaffType.SINGLE_BASS) {
            int high = 0;
            int low = 0;
            for (Voice v : part.voices()) {
                int[] n = ScoreOps.sides(v.events());
                high += n[0];
                low += n[1];
            }
            if (high > low) return ScoreOps.ERR_STAFF_MOSTLY_HIGH;
        }
        if (part.staffType() == StaffType.GRAND && ScoreOps.mergeStaves(part) == null) return ScoreOps.ERR_STAFF_NOT_EMPTY;
        return null;
    }

    /** 全谱最后一个事件的结束 tick（空谱为 0）。 */
    public static int lastTick(Score score) {
        return score.endTick();
    }

    /** 起点恰为该 tick 的事件在 {@code Voice.events} 中的下标；没有或下标越界返回 -1。 */
    static int indexStartingAt(Score score, int part, int voice, int tick) {
        Voice v = voice(score, part, voice);
        if (v == null) return -1;
        List<Event> ev = v.events();
        for (int i = 0; i < ev.size(); i++) {
            if (ev.get(i).tick() == tick) return i;
        }
        return -1;
    }

    /** 下标合法时返回旋律线，否则 null。 */
    static Voice voice(Score score, int part, int voice) {
        if (part < 0 || part >= score.parts().size()) return null;
        List<Voice> vs = score.parts().get(part).voices();
        if (voice < 0 || voice >= vs.size()) return null;
        return vs.get(voice);
    }
}
