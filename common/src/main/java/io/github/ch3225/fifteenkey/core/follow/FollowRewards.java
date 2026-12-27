package io.github.ch3225.fifteenkey.core.follow;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.follow.FollowSession.Result;

import java.util.ArrayList;
import java.util.List;

/**
 * 跟弹的结算换成哪些成就、多少奖励（决策 #63）。不依赖 Minecraft：各版本的服务端代码只管发放，规则都在这里。
 *
 * <p>成就是给玩家找乐子的，不防作弊：结算是客户端算好报上来的，服务端只做最基本的范围检查。</p>
 */
public final class FollowRewards {
    /** 成就的名字（成就文件 {@code main/<名字>.json}）。 */
    public static final String COMPLETE = "follow_complete";
    public static final String ALL_HIT = "all_hit";
    public static final String LONG_ALL_HIT = "long_all_hit";

    /** “弹完了一首”至少要有这么多个音，而且中了一半以上。 */
    public static final int COMPLETE_MIN_NOTES = 10;
    /** “全中”和幸运至少要有这么多个音：免得写一首只有几个音的谱子来刷。 */
    public static final int ALL_HIT_MIN_NOTES = 30;
    /** 幸运分三档（决策 #68）：命中率到这个百分数给幸运 I / II，全中给幸运 III。 */
    public static final int LUCK_1_PERCENT = 80;
    public static final int LUCK_2_PERCENT = 95;
    public static final int LUCK_MAX_LEVEL = 3;
    /** 这么长（秒）以上的曲子全中，另有一个成就。 */
    public static final double LONG_SECONDS = 180;

    /** 一个游戏日的刻数。 */
    public static final int DAY_TICKS = 24000;
    /** 幸运最多给三个游戏日。 */
    public static final int LUCK_MAX_TICKS = 3 * DAY_TICKS;

    private FollowRewards() {
    }

    /** 报上来的结算像不像话（客户端发来的，范围不对的直接不理）。 */
    public static boolean plausible(Result r) {
        return r != null && r.notes() > 0 && r.notes() <= 200_000 && r.hit() >= 0 && r.hit() <= r.notes()
                && r.seconds() > 0 && r.seconds() <= 4 * 3600 && r.title() != null;
    }

    /** 弹完了一首：中了一半以上（练习模式也算）。 */
    public static boolean complete(Result r) {
        return r.notes() >= COMPLETE_MIN_NOTES && r.hit() * 2L >= r.notes();
    }

    /** 整首全中。练习模式会停下来等，不算；音乐盒调得比原速慢的也不算（决策 #65）。 */
    public static boolean allHit(Result r) {
        return !r.practice() && !r.slowed() && r.allHit() && r.notes() >= ALL_HIT_MIN_NOTES;
    }

    /** 这份结算挣到的成就（不含要看场合的彩蛋）。 */
    public static List<String> advancements(Result r) {
        List<String> out = new ArrayList<>();
        if (complete(r)) {
            out.add(COMPLETE);
        }
        if (allHit(r)) {
            out.add(ALL_HIT);
            if (r.seconds() >= LONG_SECONDS) {
                out.add(LONG_ALL_HIT);
            }
        }
        return out;
    }

    /**
     * 这份结算给几级“幸运”（决策 #68）：0 = 不给；中了八成给 I，九成五给 II，全中给 III。
     * 门槛和“全中”的成就一样：练习模式不算，音乐盒调得比原速慢的不算，至少 {@link #ALL_HIT_MIN_NOTES} 个音。
     * 幸运在原版里几乎只影响钓鱼的战利品（III 级大约等于一个“海之眷顾 III”），生存模式里也拿不到，所以不破坏平衡（用户定的）。
     */
    public static int luckLevel(Result r) {
        if (r.practice() || r.slowed() || r.notes() < ALL_HIT_MIN_NOTES) {
            return 0;
        }
        if (r.allHit()) {
            return LUCK_MAX_LEVEL;
        }
        long hit100 = r.hit() * 100L;
        return hit100 >= (long) LUCK_2_PERCENT * r.notes() ? 2 : hit100 >= (long) LUCK_1_PERCENT * r.notes() ? 1 : 0;
    }

    /**
     * 曲终的音效录的是 C 调（一个只用 1、2、5 三个音的长音，大调、小调的曲子后面都不冲突；九成五、全中另有一声、三声很轻的铃）；
     * 放的时候移到谱子的调上，接在曲子后面不跑调（决策 #71）。
     *
     * @param tonic 谱子的 1 是哪个音（0 = C … 11 = B）
     * @return 播放的音高倍数：往上最多移五个半音（F），再高就往下移（升 F = 低六个半音），变化最小
     */
    public static float finalePitch(int tonic) {
        int t = Math.floorMod(tonic, 12);
        return (float) Math.pow(2, (t > 5 ? t - 12 : t) / 12.0);
    }

    /**
     * 给多少刻“幸运”：曲子每一分钟给一个游戏日，三个游戏日封顶（三档都这么算，等级只看命中率）；{@link #luckLevel} 是 0 时 0。
     */
    public static int luckTicks(Result r) {
        if (luckLevel(r) == 0) {
            return 0;
        }
        return (int) Math.max(1, Math.min(LUCK_MAX_TICKS, Math.round(r.seconds() / 60.0 * DAY_TICKS)));
    }

    // =========================================================== 彩蛋：在对的场合演奏对的曲子

    /** 场合。 */
    public enum Scene {
        /** 在下界。 */
        NETHER,
        /** 雷雨天。 */
        THUNDER,
        /** 下雨（或雷雨）时。 */
        RAIN,
        /** 夜里。 */
        NIGHT,
        /** 夜里，头顶看得见天。 */
        NIGHT_SKY,
        /** 日出前后。 */
        DAWN,
        /** 旁边有蛋糕。 */
        CAKE,
        /** 在樱花林里。 */
        CHERRY
    }

    /**
     * 一个彩蛋。
     *
     * @param preset      哪一首自带的曲子（预置曲的文件名，不带命名空间）
     * @param scene       在什么场合弹完它
     * @param advancement 给哪个成就
     */
    public record Egg(String preset, Scene scene, String advancement) {
    }

    public static final List<Egg> EGGS = List.of(
            new Egg("galop_infernal", Scene.NETHER, "egg_underworld"), // 康康舞曲出自《地狱中的奥菲欧》
            new Egg("symphony_5", Scene.THUNDER, "egg_fate"),
            new Egg("raindrop_prelude", Scene.RAIN, "egg_raindrop"),
            new Egg("eine_kleine_nachtmusik", Scene.NIGHT, "egg_serenade"),
            new Egg("mondschein", Scene.NIGHT_SKY, "egg_moonlight"),
            new Egg("morgenstimmung", Scene.DAWN, "egg_morning"),
            new Egg("happy_birthday", Scene.CAKE, "egg_birthday"),
            new Egg("sakura", Scene.CHERRY, "egg_sakura"));

    /**
     * 这首预置曲的彩蛋；没有 = null。
     *
     * @param presetId 服务端的预置曲编号，带命名空间：{@code fifteen_key_ensemble:sakura}。
     *                 别的数据包里文件名相同的曲子（别的命名空间）不算。
     */
    public static Egg eggFor(String presetId) {
        String own = KeyboardTheme.MOD_ID + ":";
        if (presetId == null || !presetId.startsWith(own)) {
            return null;
        }
        String name = presetId.substring(own.length());
        for (Egg e : EGGS) {
            if (e.preset().equals(name)) {
                return e;
            }
        }
        return null;
    }

    /** 一天里的时刻（世界时间，随便多大）是不是夜里：13000–23000 刻。 */
    public static boolean night(long dayTime) {
        long t = Math.floorMod(dayTime, (long) DAY_TICKS);
        return t >= 13000 && t < 23000;
    }

    /** 是不是日出前后：22500 刻到第二天 3000 刻（曲子有三分钟，窗口留得宽一些）。 */
    public static boolean dawn(long dayTime) {
        long t = Math.floorMod(dayTime, (long) DAY_TICKS);
        return t >= 22500 || t < 3000;
    }
}
