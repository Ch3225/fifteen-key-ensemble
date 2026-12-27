package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.ch3225.fifteenkey.core.edit.EditTesting.*;
import static org.junit.jupiter.api.Assertions.*;

/** 多个音的整体操作：移音高、删除、改时长、复制粘贴。 */
class GroupOpsTest {
    static NoteRef r(int tick, int midi) {
        return new NoteRef(0, 0, tick, midi);
    }

    // ------------------------------------------------------------------ 移音高

    @Test
    void chromaticMovesAllAndChordNotesDoNotSwallowEachOther() {
        Score s = score(treble(c(0, 480, 60, 62), c(480, 480, 64)));
        // C4 D4 同时上移一个全音：D4 先移到 E4，C4 再移到 D4——两个音都还在
        GroupOps.MovedAll m = GroupOps.moveChromatic(s, List.of(r(0, 60), r(0, 62), r(480, 64)), 2);
        ok(m.score());
        assertEquals(List.of(62, 64), midis(events(m.score(), 0, 0).get(0)));
        assertEquals(List.of(66), midis(events(m.score(), 0, 0).get(1)));
        assertEquals(List.of(r(0, 62), r(0, 64), r(480, 66)), m.refs());
        // 向下同理
        GroupOps.MovedAll d = GroupOps.moveChromatic(s, List.of(r(0, 60), r(0, 62)), -2);
        assertEquals(List.of(58, 60), midis(events(d.score(), 0, 0).get(0)));
    }

    @Test
    void octaveAndDiatonicGroup() {
        Score s = score(1, treble(c(0, 480, 60), c(480, 480, 64)));
        GroupOps.MovedAll o = GroupOps.moveOctave(s, List.of(r(0, 60), r(480, 64)), 1);
        assertEquals(List.of(72), midis(events(o.score(), 0, 0).get(0)));
        assertEquals(List.of(76), midis(events(o.score(), 0, 0).get(1)));
        // G 大调里 E4 上一格是 ♯F4，C4 上一格是 D4
        GroupOps.MovedAll t = GroupOps.moveDiatonic(s, List.of(r(0, 60), r(480, 64)), 1);
        assertEquals(List.of(62), midis(events(t.score(), 0, 0).get(0)));
        assertEquals(List.of(66), midis(events(t.score(), 0, 0).get(1)));
        assertEquals(List.of(r(0, 62), r(480, 66)), t.refs());
    }

    @Test
    void refusalWhenAnyNoteCannotMoveLeavesNothingMoved() {
        Score s = score(treble(c(0, 480, 60), c(480, 480, 120)));
        assertKey(ScoreOps.ERR_PITCH_OUT_OF_RANGE, () -> GroupOps.moveOctave(s, List.of(r(0, 60), r(480, 120)), 1));
        assertKey(ScoreOps.ERR_NOTE_NOT_FOUND, () -> GroupOps.moveChromatic(s, List.of(r(0, 61)), 1));
        GroupOps.MovedAll z = GroupOps.moveChromatic(s, List.of(r(0, 60)), 0);
        assertSame(s, z.score());
    }

    @Test
    void mergeIntoUnselectedChordNote() {
        Score s = score(treble(c(0, 480, 60, 62)));
        GroupOps.MovedAll m = GroupOps.moveChromatic(s, List.of(r(0, 60)), 2);
        assertEquals(List.of(62), midis(events(m.score(), 0, 0).get(0)));
        assertEquals(List.of(r(0, 62)), m.refs());
    }

    // ------------------------------------------------------------------ 删除、改时长

    @Test
    void removeAllAcrossEvents() {
        Score s = score(treble(c(0, 480, 60, 64), c(480, 480, 65)));
        Score out = ok(GroupOps.removeAll(s, List.of(r(0, 64), r(480, 65))));
        assertEquals(1, events(out, 0, 0).size());
        assertEquals(List.of(60), midis(events(out, 0, 0).get(0)));
        assertKey(ScoreOps.ERR_NOTE_NOT_FOUND, () -> GroupOps.removeAll(s, List.of(r(0, 64), r(960, 1))));
    }

    @Test
    void setDurationOnSeveralEvents() {
        Score s = score(treble(c(0, 480, 60), c(480, 480, 62), c(960, 480, 64), c(1440, 480, 65)));
        List<EventRef> all = List.of(new EventRef(0, 0, 1440), new EventRef(0, 0, 0), new EventRef(0, 0, 480),
                new EventRef(0, 0, 960));
        // 全部改成二分：第 1 个吃掉第 2 个，第 3 个吃掉第 4 个
        GroupOps.Resized h = GroupOps.setDuration(s, all, H);
        ok(h.score());
        assertEquals(2, events(h.score(), 0, 0).size());
        assertEquals(960, events(h.score(), 0, 0).get(0).duration());
        assertEquals(List.of(new EventRef(0, 0, 0), new EventRef(0, 0, 960)), h.events());
        // 改成八分：都变短，留空隙
        GroupOps.Resized e = GroupOps.setDuration(s, all, E);
        assertEquals(4, events(e.score(), 0, 0).size());
        assertTrue(events(e.score(), 0, 0).stream().allMatch(ev -> ev.duration() == 240));
        assertThrows(EditException.class, () -> GroupOps.setDuration(s, List.of(new EventRef(0, 0, 10)), Q));
    }

    // ------------------------------------------------------------------ 复制、粘贴

    @Test
    void copyKeepsSelectedPitchesSpellingAndInternalTiesOnly() {
        Spelling eFlat = new Spelling(2, -1);
        ChordEvent a = new ChordEvent(480, 480, List.of(new NotePitch(60, null, true, null),
                new NotePitch(63, eFlat, false, null), new NotePitch(67, null, true, null)), 90, null, null);
        Score s = score(treble(c(0, 480, 55), a, c(960, 480, 60, 67)));
        GroupOps.Clip clip = GroupOps.copy(s, List.of(new NoteRef(0, 0, 480, 60), new NoteRef(0, 0, 480, 63),
                new NoteRef(0, 0, 960, 60)));
        assertEquals(960, clip.length());
        assertEquals(2, clip.items().size());
        GroupOps.Clip.Item first = clip.items().get(0);
        assertEquals(0, first.offset());
        assertEquals(90, first.velocity());
        assertEquals(List.of(60, 63), first.pitches().stream().map(NotePitch::midi).toList());
        assertTrue(first.pitches().get(0).tieNext(), "后继 C4 也复制了：保留延音线");
        assertEquals(eFlat, first.pitches().get(1).spelling());
        assertEquals(3, clip.noteCount());
        assertTrue(GroupOps.copy(s, List.of()).isEmpty());
    }

    @Test
    void pasteOverwritesAndReturnsRefsAndEnd() {
        Score s = score(treble(c(0, 480, 60, 64), c(480, 480, 65), c(960, 960, 67)));
        GroupOps.Clip clip = GroupOps.copy(s, List.of(r(0, 60), r(0, 64), r(480, 65)));
        // 粘贴到第 3 拍：覆盖原来的二分音符 G4
        GroupOps.Pasted p = GroupOps.paste(s, 0, 960, clip);
        ok(p.score());
        assertEquals(1920, p.endTick());
        assertEquals(List.of(60, 64), midis(events(p.score(), 0, 0).get(2)));
        assertEquals(List.of(65), midis(events(p.score(), 0, 0).get(3)));
        assertEquals(4, events(p.score(), 0, 0).size());
        assertEquals(List.of(r(960, 60), r(960, 64), r(1440, 65)), p.refs());
        // 再粘贴一次（从上次的终点）：接在后面
        GroupOps.Pasted p2 = GroupOps.paste(p.score(), 0, p.endTick(), clip);
        assertEquals(2880, p2.endTick());
        assertEquals(6, events(ok(p2.score()), 0, 0).size());
        // 空片段
        assertSame(s, GroupOps.paste(s, 0, 0, GroupOps.copy(s, List.of())).score());
    }

    @Test
    void pasteClampsStavesAndMergesSameSpan() {
        // 两行谱表的声部：上行 C5，下行 C3，同一时刻、同一时长
        Score grand = score(part(StaffType.GRAND, voice(0, c(0, 480, 72)), voice(1, c(0, 480, 48))));
        GroupOps.Clip clip = GroupOps.copy(grand, List.of(new NoteRef(0, 0, 0, 72), new NoteRef(0, 1, 0, 48)));
        assertEquals(List.of(0, 1), clip.items().stream().map(GroupOps.Clip.Item::staff).toList());
        // 粘贴到只有一行的声部：两个音夹到同一行，合成一个和弦
        Score s = score(treble(c(0, 480, 60)), treble());
        GroupOps.Pasted p = GroupOps.paste(s, 1, 480, clip);
        ok(p.score());
        assertEquals(List.of(48, 72), midis(events(p.score(), 1, 0).get(0)));
        assertEquals(List.of(new NoteRef(1, 0, 480, 72), new NoteRef(1, 0, 480, 48)), p.refs());
        // 粘贴回两行谱表：各回各行
        GroupOps.Pasted g = GroupOps.paste(grand, 0, 1920, clip);
        ok(g.score());
        assertEquals(List.of(72), midis(events(g.score(), 0, 0).get(1)));
        assertEquals(List.of(48), midis(events(g.score(), 0, 1).get(1)));
    }

    @Test
    void pasteIntoStaffWithoutVoiceCreatesIt() {
        Score s = score(part(StaffType.GRAND, voice(0, c(0, 480, 72))));
        GroupOps.Clip clip = new GroupOps.Clip(480, List.of(new GroupOps.Clip.Item(1, 0, 480,
                List.of(NotePitch.of(48)), 100)));
        GroupOps.Pasted p = GroupOps.paste(s, 0, 0, clip);
        ok(p.score());
        assertEquals(1, ScoreQuery.voiceOfStaff(p.score().parts().get(0), 1));
        assertEquals(List.of(new NoteRef(0, 1, 0, 48)), p.refs());
        assertKey(ScoreOps.ERR_TICK_OUT_OF_RANGE, () -> GroupOps.paste(s, 0, -1, clip));
        assertKey(ScoreOps.ERR_PART_OUT_OF_RANGE, () -> GroupOps.paste(s, 3, 0, clip));
    }
}
