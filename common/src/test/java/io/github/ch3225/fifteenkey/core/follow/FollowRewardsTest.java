package io.github.ch3225.fifteenkey.core.follow;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.follow.FollowSession.Result;
import io.github.ch3225.fifteenkey.core.score.PresetIds;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 结算换成就和幸运的规则（决策 #63）。 */
class FollowRewardsTest {
    private static Result result(int notes, int hit, double seconds, boolean practice) {
        return new Result("t", notes, hit, seconds, practice, false);
    }

    @Test
    void halfTheNotesIsEnoughToHavePlayedThePiece() {
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(result(100, 50, 60, false)));
        assertEquals(List.of(), FollowRewards.advancements(result(100, 49, 60, false)));
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(result(100, 100, 60, true)), "练习模式也算弹完");
        assertEquals(List.of(), FollowRewards.advancements(result(9, 9, 60, false)), "音太少不算");
    }

    @Test
    void allHitNeedsRealTimeAndEnoughNotes() {
        assertEquals(List.of(FollowRewards.COMPLETE, FollowRewards.ALL_HIT),
                FollowRewards.advancements(result(30, 30, 60, false)));
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(result(29, 29, 60, false)));
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(result(300, 299, 60, false)), "漏一个就不是全中");
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(result(300, 300, 60, true)), "练习模式不算全中");
        assertEquals(List.of(FollowRewards.COMPLETE, FollowRewards.ALL_HIT, FollowRewards.LONG_ALL_HIT),
                FollowRewards.advancements(result(300, 300, 180, false)));
        assertEquals(List.of(FollowRewards.COMPLETE, FollowRewards.ALL_HIT),
                FollowRewards.advancements(result(300, 300, 179.9, false)));
    }

    @Test
    void aSlowedDownMusicBoxCountsLikePractice() {
        // 决策 #65：把音乐盒调慢以后全中，只算弹完，不给“一音不差”和幸运
        Result slowed = new Result("t", 300, 300, 240, false, true, true);
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(slowed));
        assertEquals(0, FollowRewards.luckTicks(slowed));
        assertEquals(0, FollowRewards.luckLevel(slowed));
        assertEquals(0, FollowRewards.luckLevel(new Result("t", 300, 290, 240, false, true, true)), "调慢了，中九成五也不给");
        assertTrue(FollowRewards.complete(slowed));
        Result normal = new Result("t", 300, 300, 240, false, true, false);
        assertEquals(List.of(FollowRewards.COMPLETE, FollowRewards.ALL_HIT, FollowRewards.LONG_ALL_HIT),
                FollowRewards.advancements(normal));
        assertEquals(72000, FollowRewards.luckTicks(normal));
        assertEquals(3, FollowRewards.luckLevel(normal));
    }

    @Test
    void luckComesInThreeLevelsByHowManyNotesWereHit() {
        // 决策 #68：八成 → I，九成五 → II，全中 → III
        assertEquals(3, FollowRewards.luckLevel(result(300, 300, 120, false)));
        assertEquals(2, FollowRewards.luckLevel(result(300, 299, 120, false)), "错一个不再归零");
        assertEquals(2, FollowRewards.luckLevel(result(300, 285, 120, false)), "正好九成五");
        assertEquals(1, FollowRewards.luckLevel(result(300, 284, 120, false)));
        assertEquals(1, FollowRewards.luckLevel(result(300, 240, 120, false)), "正好八成");
        assertEquals(0, FollowRewards.luckLevel(result(300, 239, 120, false)));
        assertEquals(0, FollowRewards.luckLevel(result(300, 0, 120, false)));
        // 音的个数除不尽时不靠四舍五入：39 个音的九成五是 37.05 个，中 37 个还差一点
        assertEquals(1, FollowRewards.luckLevel(result(39, 37, 120, false)));
        assertEquals(2, FollowRewards.luckLevel(result(39, 38, 120, false)));
        assertEquals(3, FollowRewards.luckLevel(result(39, 39, 120, false)));
        assertEquals(1, FollowRewards.luckLevel(result(31, 25, 120, false)), "25 / 31 ≈ 80.6%");
        assertEquals(0, FollowRewards.luckLevel(result(31, 24, 120, false)), "24 / 31 ≈ 77.4%");
    }

    @Test
    void luckNeedsARealPerformance() {
        // 门槛和“一音不差”一样：练习模式不算，至少三十个音
        assertEquals(0, FollowRewards.luckLevel(result(300, 300, 120, true)));
        assertEquals(0, FollowRewards.luckLevel(result(300, 290, 120, true)));
        assertEquals(0, FollowRewards.luckLevel(result(29, 29, 120, false)));
        assertEquals(0, FollowRewards.luckLevel(result(29, 28, 120, false)));
        assertEquals(3, FollowRewards.luckLevel(result(30, 30, 120, false)));
        assertEquals(1, FollowRewards.luckLevel(result(30, 24, 120, false)));
        // 没全中也有幸运，但“一音不差”的成就还是只给全中
        Result almost = result(300, 299, 240, false);
        assertEquals(List.of(FollowRewards.COMPLETE), FollowRewards.advancements(almost));
        assertFalse(FollowRewards.allHit(almost));
    }

    @Test
    void luckGrowsWithThePieceAndStopsAtThreeDays() {
        // 时长三档都一样，只看曲子长短
        assertEquals(48000, FollowRewards.luckTicks(result(300, 299, 120, false)));
        assertEquals(48000, FollowRewards.luckTicks(result(300, 240, 120, false)));
        assertEquals(0, FollowRewards.luckTicks(result(300, 239, 120, false)));
        assertEquals(0, FollowRewards.luckTicks(result(300, 300, 120, true)));
        assertEquals(0, FollowRewards.luckTicks(result(20, 20, 120, false)), "不够门槛");
        assertEquals(24000, FollowRewards.luckTicks(result(300, 300, 60, false)), "一分钟一个游戏日");
        assertEquals(12000, FollowRewards.luckTicks(result(300, 300, 30, false)));
        assertEquals(48000, FollowRewards.luckTicks(result(300, 300, 120, false)));
        assertEquals(72000, FollowRewards.luckTicks(result(300, 300, 180, false)));
        assertEquals(72000, FollowRewards.luckTicks(result(3000, 3000, 359, false)), "三个游戏日封顶");
    }

    @Test
    void implausibleReportsAreIgnored() {
        assertTrue(FollowRewards.plausible(result(100, 100, 60, false)));
        assertFalse(FollowRewards.plausible(null));
        assertFalse(FollowRewards.plausible(result(0, 0, 60, false)));
        assertFalse(FollowRewards.plausible(result(10, 11, 60, false)));
        assertFalse(FollowRewards.plausible(result(10, -1, 60, false)));
        assertFalse(FollowRewards.plausible(result(10, 10, 0, false)));
        assertFalse(FollowRewards.plausible(result(10, 10, 1e9, false)));
        assertFalse(FollowRewards.plausible(result(1_000_000, 10, 60, false)));
    }

    @Test
    void everyEggBelongsToAPresetThatExists() {
        Set<String> ids = new HashSet<>(PresetIds.all());
        Set<String> names = new HashSet<>();
        for (FollowRewards.Egg e : FollowRewards.EGGS) {
            assertTrue(ids.contains(e.preset()), e.preset() + " 不是自带的曲子");
            assertTrue(names.add(e.advancement()), e.advancement() + " 重复了");
        }
    }

    @Test
    void eggsAreFoundByTheIdTheServerUses() {
        // 服务端的预置曲编号带命名空间（PresetScoreManager：namespace + ":" + 文件名）
        for (FollowRewards.Egg e : FollowRewards.EGGS) {
            assertSame(e, FollowRewards.eggFor("fifteen_key_ensemble:" + e.preset()));
            assertNull(FollowRewards.eggFor(e.preset()), "不带命名空间的不是服务端给的编号");
            assertNull(FollowRewards.eggFor("another_pack:" + e.preset()), "别的数据包里同名的曲子不算");
        }
        assertNull(FollowRewards.eggFor("fifteen_key_ensemble:twinkle"));
        assertNull(FollowRewards.eggFor(""));
        assertNull(FollowRewards.eggFor(null));
    }

    @Test
    void nightAndDawnByTheWorldClock() {
        assertFalse(FollowRewards.night(6000), "正午");
        assertFalse(FollowRewards.night(12999));
        assertTrue(FollowRewards.night(13000));
        assertTrue(FollowRewards.night(18000), "午夜");
        assertTrue(FollowRewards.night(24000L * 7 + 22999), "过了很多天也一样");
        assertFalse(FollowRewards.night(23000));
        assertTrue(FollowRewards.dawn(22500));
        assertTrue(FollowRewards.dawn(23999));
        assertTrue(FollowRewards.dawn(0));
        assertTrue(FollowRewards.dawn(24000L * 3 + 2999));
        assertFalse(FollowRewards.dawn(3000));
        assertFalse(FollowRewards.dawn(22499));
        assertFalse(FollowRewards.dawn(12000));
    }
}
