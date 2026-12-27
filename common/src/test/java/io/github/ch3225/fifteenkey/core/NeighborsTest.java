package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowHost.Played;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Kind;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Source;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 名单里的选择在游戏运行期间记住（static），所以每个测试用自己的谱子 key 和玩家编号。 */
class NeighborsTest {
    private final FollowSession session = new FollowSession();
    private final Neighbors neighbors = new Neighbors(15);
    private long now;

    /** 放着音乐盒（key = null 时没有）、这些玩家各弹一个音，过 dt 秒。 */
    private void step(double dt, String box, int part, String... players) {
        now += (long) (dt * 1e9);
        Score s = PresetScores.get("jingle_bells");
        session.update(now, box == null ? List.of() : List.of(new Source(Kind.BOX, box, box, false, () -> s, false, now / 1e9, 0)), -1, k -> true);
        if (box != null && session.part() != part) {
            session.choosePart(part);
        }
        neighbors.update(dt, session, java.util.Arrays.stream(players).map(p -> new Played(p, p, 40)).toList(), k -> 0);
    }

    /** 有图形的，按先来后到：声部号或玩家编号。 */
    private String shown() {
        return neighbors.sources().stream().filter(s -> s.shape() >= 0).map(s -> s.part < 0 ? s.name : "" + s.part).collect(Collectors.joining(" "));
    }

    private Neighbors.Source find(String who) {
        return neighbors.sources().stream().filter(s -> (s.part < 0 ? s.name : "" + s.part).equals(who)).findFirst().orElseThrow();
    }

    @Test
    void scoreGetsLeadAndTheMostProminentPart() {
        step(0.05, "near-auto", -1);
        List<Integer> parts = session.track().partsByProminence();
        assertEquals(parts.size(), neighbors.sources().size());
        assertEquals(parts.get(0) + " " + parts.get(1), shown());
        assertEquals(0, find("" + parts.get(0)).shape(), "主声部是五角星");
        step(0.05, "near-auto", parts.get(0));
        assertEquals(parts.size() - 1, neighbors.sources().size(), "跟着的声部不在名单里");
        assertEquals(parts.get(1) + " " + parts.get(2), shown());
        step(0.05, "near-auto", -1, "z1");
        step(0.05, "near-auto", parts.get(1));
        assertEquals(parts.get(0) + " " + parts.get(2) + " z1", shown(), "换跟的声部不改变先后");
        step(0.05, "near-auto", -1);
        assertEquals(parts.get(0) + " " + parts.get(1) + " z1", shown());
        step(0.05, null, -1);
        assertEquals("z1", shown(), "谱子停了，声部就没有了");
    }

    @Test
    void firstComeFirstServed() {
        step(0.05, null, -1, "a1", "a2");
        step(0.05, "near-order", -1);
        String lead = "" + session.track().partsByProminence().get(0);
        assertEquals("a1 a2 " + lead, shown(), "只剩一个位置，给主声部");
        step(0.05, "near-order", -1, "a3");
        assertEquals("a1 a2 " + lead, shown(), "后来的不挤掉别人");
        int shape = find("a2").shape();
        for (int i = 0; i < 65; i++) {
            step(0.1, "near-order", -1, "a2", "a3");
        }
        assertEquals("a2 " + lead + " " + session.track().partsByProminence().get(1), shown(), "a1 停了，排在前面的补上");
        assertEquals(shape, find("a2").shape(), "图形不变");
    }

    @Test
    void choicesAreKept() {
        step(0.05, null, -1, "b1", "b2", "b3", "b4", "b5", "b6");
        assertEquals("b1 b2 b3", shown());
        neighbors.toggle(find("b4"));
        neighbors.toggle(find("b5"));
        assertTrue(neighbors.isFull());
        neighbors.toggle(find("b6"));
        assertEquals("b1 b2 b3 b4 b5", shown(), "五种图形用完了");
        neighbors.toggle(find("b1"));
        assertEquals("b2 b3 b4 b5", shown());
        assertFalse(neighbors.isFull());
        int before = find("b2").shape();
        neighbors.nextShape(find("b2"));
        int after = find("b2").shape();
        assertNotEquals(before, after);
        step(7, null, -1);
        assertTrue(neighbors.sources().isEmpty());
        step(0.05, null, -1, "b1", "b2");
        assertEquals("b2", shown(), "关掉的还是关着");
        assertEquals(after, find("b2").shape(), "换过的图形还是那个");
    }

    /** 自动给第二个图形的伴奏声部，每首曲子听过、想过，应该是这一个。 */
    @Test
    void prominentPartOfEveryPreset() {
        Map<String, String> expected = Map.ofEntries(Map.entry("auld_lang_syne", "Flute"), Map.entry("canon_in_d", "Voice II"),
                Map.entry("eine_kleine_nachtmusik", "Violin II"), Map.entry("fur_elise", "Broken chords"), Map.entry("jingle_bells", "Counter-melody"),
                Map.entry("turkish_march", "Left hand"), Map.entry("twinkle", "Counter-melody"), Map.entry("wedding_march", "Strings"));
        expected.forEach((id, name) -> {
            FollowTrack t = new FollowTrack(PresetScores.get(id));
            String got = t.partName(t.partsByProminence().get(1));
            assertTrue(got.startsWith(name), id + ": " + got);
        });
    }
}
