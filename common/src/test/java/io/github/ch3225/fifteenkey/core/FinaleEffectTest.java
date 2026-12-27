package io.github.ch3225.fifteenkey.core;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.core.follow.FollowRewards;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 一首曲子弹完、成绩够了时十五个按钮一起亮、响一声音效（决策 #71）：三档，和给几级“幸运”同一套门槛；光和音效一样长，铃响时跟着亮一下。 */
class FinaleEffectTest {
    private static final double FRAME = 1 / 60.0;

    private static KeyEffects effects() {
        KeyEffects fx = new KeyEffects(15);
        fx.layout(1.3, 0.22);
        return fx;
    }

    private static void run(KeyEffects fx, double seconds) {
        for (double t = 0; t < seconds - 1e-9; t += FRAME) {
            fx.tick(FRAME);
        }
    }

    // =========================================================== 光

    @Test
    void nothingGlowsUntilItStarts() {
        KeyEffects fx = effects();
        run(fx, 1);
        assertEquals(0, fx.finaleTier());
        for (int k = 0; k < 15; k++) {
            assertEquals(0.0, fx.finaleLight(k));
        }
        Triangles t = new Triangles();
        fx.renderFinale(t, new Mesh(), PLACE, 10, 4.4, Mesh.rimAngles(10, 4.4));
        assertEquals(0, t.vertices);
    }

    @Test
    void theLightSpreadsFromTheMiddleKeyOutwards() {
        KeyEffects fx = effects();
        fx.finale(1);
        run(fx, 0.06);
        assertTrue(fx.finaleLight(7) > 0.1, "正中间的键先亮");
        assertEquals(0.0, fx.finaleLight(6), "挨着它的还没亮");
        run(fx, 0.09);
        assertTrue(fx.finaleLight(6) > 0, "然后是挨着它的");
        assertEquals(0.0, fx.finaleLight(5), "再远一格的还没亮");
        assertEquals(0.0, fx.finaleLight(0), "角上的最后");
        run(fx, 0.25);
        for (int corner : new int[]{0, 4, 10, 14}) {
            assertTrue(fx.finaleLight(corner) > 0.1, "过一会儿角上的也亮了");
        }
    }

    @Test
    void everyTierLightsEveryKeyFullyAndIsDarkAgainOnTime() {
        for (int tier = 1; tier <= 3; tier++) {
            KeyEffects fx = effects();
            fx.finale(tier);
            assertEquals(tier, fx.finaleTier());
            double[] most = new double[15];
            double total = KeyEffects.finaleSeconds(tier);
            for (double t = 0; t < total - 2 * FRAME; t += FRAME) {
                fx.tick(FRAME);
                for (int k = 0; k < 15; k++) {
                    double e = fx.finaleLight(k);
                    assertTrue(e >= 0 && e <= 1.0001, "亮度在 0..1 之间");
                    most[k] = Math.max(most[k], e);
                }
            }
            for (int k = 0; k < 15; k++) {
                assertTrue(most[k] > 0.8, "第 " + tier + " 档每个键都亮透过：" + k + " = " + most[k]);
                assertTrue(fx.finaleLight(k) < 0.05, "快结束时已经暗下去，不是突然灭掉：" + fx.finaleLight(k));
            }
            run(fx, 0.2);
            assertEquals(0, fx.finaleTier(), "到时间就结束");
            assertEquals(0.0, fx.finaleLight(7));
        }
        assertTrue(KeyEffects.finaleSeconds(1) < KeyEffects.finaleSeconds(2));
        assertTrue(KeyEffects.finaleSeconds(2) < KeyEffects.finaleSeconds(3), "档次越高亮得越久");
    }

    @Test
    void silverAndGoldKeepAHintOfEachKeysOwnColour() {
        java.util.Set<Integer> silvers = new java.util.HashSet<>();
        for (int argb : KeyboardTheme.NOTE_ARGB) {
            int rgb = argb & 0xFFFFFF;
            assertEquals(rgb, KeyEffects.finaleColor(1, rgb), "八成：就是键自己的颜色");
            int silver = KeyEffects.finaleColor(2, rgb);
            assertNotEquals(KeyEffects.SILVER, silver, "不是纯银");
            assertTrue(far(silver, KeyEffects.SILVER) < far(silver, rgb), "但是偏银");
            silvers.add(silver);
            int gold = KeyEffects.finaleColor(3, rgb);
            assertTrue(far(gold, KeyEffects.GOLD) < far(gold, rgb), "全中：金色为主");
            assertTrue(far(gold, KeyEffects.GOLD) < far(gold, KeyEffects.SILVER));
        }
        assertEquals(KeyboardTheme.NOTE_ARGB.length, silvers.size(), "七种键的银光各不相同");
    }

    private static double far(int a, int b) {
        return Math.hypot(Math.hypot((a >> 16 & 255) - (b >> 16 & 255), (a >> 8 & 255) - (b >> 8 & 255)), (a & 255) - (b & 255));
    }

    @Test
    void onlyAFullRunSendsUpSparkles() {
        for (int tier = 1; tier <= 3; tier++) {
            KeyEffects fx = effects();
            fx.finale(tier);
            int most = 0;
            for (double t = 0; t < 2.5; t += FRAME) {
                fx.tick(FRAME);
                most = Math.max(most, fx.sparks());
            }
            if (tier == 3) {
                assertTrue(most > 10, "全中有光点飘起来：" + most);
            } else {
                assertEquals(0, most, "八成、九成五没有");
            }
        }
    }

    @Test
    void itDrawsInTheTierColourWhileItLasts() {
        for (int tier = 1; tier <= 3; tier++) {
            KeyEffects fx = effects();
            fx.finale(tier);
            run(fx, 0.7);
            Triangles t = new Triangles();
            fx.renderFinale(t, new Mesh(), PLACE, 10, 4.4, Mesh.rimAngles(10, 4.4));
            assertTrue(t.vertices > 0);
            for (int k = 0; k < 7; k++) {
                int want = KeyEffects.finaleColor(tier, KeyboardTheme.NOTE_ARGB[k] & 0xFFFFFF);
                assertTrue(t.rgbs.contains(want), "第 " + tier + " 档画了第 " + k + " 个键的光的颜色");
            }
        }
    }

    @Test
    void theLightJumpsWhenABellRings() {
        // 九成五：音效的 1.30 秒有一声铃；全中：0.80、1.80、2.80 秒各一声
        double[][] bells = {{}, {}, {1.30}, {0.80, 1.80, 2.80}};
        for (int tier = 2; tier <= 3; tier++) {
            for (double bell : bells[tier]) {
                KeyEffects fx = effects();
                fx.finale(tier);
                run(fx, bell - 0.15);
                double before = fx.finaleLight(7);
                run(fx, 0.17);
                double at = fx.finaleLight(7);
                assertTrue(at > before + 0.1, "第 " + tier + " 档 " + bell + " 秒：" + before + " → " + at);
                run(fx, 0.9);
                assertTrue(fx.finaleLight(7) < at - 0.1 || bell == 2.80, "亮一下又回去");
            }
        }
        KeyEffects plain = effects(); // 八成没有铃，中途自己再荡一圈
        plain.finale(1);
        run(plain, 1.3);
        double before = plain.finaleLight(7);
        run(plain, 0.22);
        assertTrue(plain.finaleLight(7) > before + 0.1);
    }

    @Test
    void theLightRunsAtTheSpeedOfTheSound() {
        // 音效移高了放得快：光也快，铃响的那一下还对得上
        double rate = Math.pow(2, 5 / 12.0);
        KeyEffects fast = effects();
        fast.finale(2, rate);
        run(fast, (1.30 - 0.15) / rate);
        double before = fast.finaleLight(7);
        run(fast, 0.17 / rate);
        assertTrue(fast.finaleLight(7) > before + 0.1, "铃在 1.30 / " + rate + " 秒响");
        run(fast, KeyEffects.finaleSeconds(2) / rate - 1.32 / rate + 0.05);
        assertEquals(0, fast.finaleTier(), "音效放完，光也结束");
        // 移低了放得慢：原速该结束的时候还亮着
        KeyEffects slow = effects();
        slow.finale(3, Math.pow(2, -6 / 12.0));
        run(slow, KeyEffects.finaleSeconds(3) + 0.1);
        assertEquals(3, slow.finaleTier());
        run(slow, KeyEffects.finaleSeconds(3) * (Math.sqrt(2) - 1) + 0.1);
        assertEquals(0, slow.finaleTier());
    }

    @Test
    void anyOtherNumberStopsIt() {
        KeyEffects fx = effects();
        fx.finale(3);
        fx.finale(0);
        assertEquals(0, fx.finaleTier());
        fx.finale(2);
        fx.finale(7);
        assertEquals(0, fx.finaleTier());
    }

    // =========================================================== 哪一档、放不放音效

    /** 放过的音效：{档次, 音高倍数}。 */
    private final List<float[]> sounds = new ArrayList<>();

    private FifteenKeyboard keyboard() {
        FifteenKeyboard k = new FifteenKeyboard(new FifteenKeyboard.Sound() {
            @Override
            public void play(int noteId, float volume) {
            }

            @Override
            public void stop(int noteId) {
            }
        }, 0, 7);
        k.setFollowHost(new FollowHost() {
            @Override
            public List<Box> boxes() {
                return List.of();
            }

            @Override
            public Hand hand() {
                return null;
            }

            @Override
            public int instrument() {
                return -1;
            }

            @Override
            public List<Played> playedByOthers() {
                return List.of();
            }

            @Override
            public void finaleSound(int tier, float pitch) {
                sounds.add(new float[]{tier, pitch});
            }
        });
        return k;
    }

    private static FollowSession.Result result(int notes, int hit, boolean practice, boolean box, boolean slowed) {
        return new FollowSession.Result("t", notes, hit, 90, practice, box, slowed);
    }

    @Test
    void theTierIsTheLuckLevel() {
        int[][] cases = {{100, 100, 3}, {100, 99, 2}, {100, 95, 2}, {100, 94, 1}, {100, 80, 1}, {100, 79, 0}, {29, 29, 0}};
        for (int[] c : cases) {
            FifteenKeyboard k = keyboard();
            sounds.clear();
            FollowSession.Result r = result(c[0], c[1], false, false, false);
            assertEquals(c[2], FollowRewards.luckLevel(r));
            k.celebrate(r);
            assertEquals(c[2], k.finaleTier(), c[1] + " / " + c[0]);
            assertEquals(c[2] > 0 ? 1 : 0, sounds.size(), "三档各有自己的音效，不够八成的没有");
            if (c[2] > 0) {
                assertEquals(c[2], (int) sounds.get(0)[0], "放的是这一档的");
            }
        }
    }

    @Test
    void practiceAndSlowedDownRunsGetNothing() {
        FifteenKeyboard k = keyboard();
        k.celebrate(result(100, 100, true, false, false));
        assertEquals(0, k.finaleTier(), "练习模式");
        k.celebrate(result(100, 100, false, true, true));
        assertEquals(0, k.finaleTier(), "调慢的音乐盒");
        assertTrue(sounds.isEmpty());
        k.celebrate(result(100, 100, false, true, false));
        assertEquals(3, k.finaleTier(), "原速的音乐盒照样算");
        assertEquals(1, sounds.size());
        assertEquals(1.0F, sounds.get(0)[1], "没有谱子的调可参考时按 C 放");
    }

    @Test
    void theSoundMovesToTheKeyOfThePiece() {
        assertEquals(1.0F, FollowRewards.finalePitch(0));
        assertEquals((float) Math.pow(2, 5 / 12.0), FollowRewards.finalePitch(5), 1e-6F, "F：高五个半音");
        assertEquals((float) Math.pow(2, -6 / 12.0), FollowRewards.finalePitch(6), 1e-6F, "升 F：低六个半音");
        assertEquals((float) Math.pow(2, -3 / 12.0), FollowRewards.finalePitch(9), 1e-6F, "A：低三个半音");
        assertEquals(FollowRewards.finalePitch(2), FollowRewards.finalePitch(14), "只看是哪个音");
        for (int tonic = 0; tonic < 12; tonic++) {
            float p = FollowRewards.finalePitch(tonic);
            assertTrue(p > 0.70F && p < 1.34F, "移得不远，声音不走样：" + p);
        }
    }

    // =========================================================== 替身

    private static final KeyEffects.Place PLACE = new KeyEffects.Place() {
        @Override
        public double x(int key) {
            return 100 + key % 5 * 26;
        }

        @Override
        public double y(int key) {
            return 100 + key / 5 * 26;
        }
    };

    /** 只数三角形、记颜色的画布。 */
    private static final class Triangles implements KeyboardCanvas {
        int vertices;
        final java.util.Set<Integer> rgbs = new java.util.HashSet<>();

        @Override
        public void triangles(float[] xy, int[] argb, int count, boolean additive) {
            vertices += count;
            for (int i = 0; i < count; i++) {
                rgbs.add(argb[i] & 0xFFFFFF);
            }
        }

        @Override
        public float pixel() {
            return 0.5F;
        }

        @Override
        public void textureRotated(String path, float x, float y, float w, float h, float degrees, float alpha) {
        }

        @Override
        public void fillSmooth(float x1, float y1, float x2, float y2, int argb) {
        }

        @Override
        public void texture(String path, int x, int y, int w, int h, float alpha) {
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
        }

        @Override
        public void text(String text, int x, int y, int argb) {
        }

        @Override
        public int textWidth(String text) {
            return text.length() * 6;
        }

        @Override
        public String translate(String key) {
            return key;
        }
    }
}
