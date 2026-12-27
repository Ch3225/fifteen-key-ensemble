package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.play.PlaybackPlan;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.play.PlaybackSource;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 播放引擎的自检命令（客户端主线程；开始 / 停止经 {@link WorldCommands#onServer} 在内置服务端线程上调用 {@link PlaybackServer}）。
 *
 * <ul>
 *   <li>{@code playstart <样例> <dx> <dy> <dz> <乐器0> [乐器1 …]}：在玩家所在方块 + (dx, dy, dz) 处开始播放样例总谱（临时总谱）。
 *       同时清零声音计数，记下开始时刻和计划（用来算“到现在应该起了多少个音”）。</li>
 *   <li>{@code playstop}：停止上一次 playstart 的位置。</li>
 *   <li>{@code playinfo} / {@code expectplay k=v …}：事实 = 客户端声源数 / 在等总谱数 / 在响的音数 / 缓存份数、
 *       服务端是否在播放、服务端进度（秒）、客户端进度（秒）、两者之差是否 &lt; 0.3 秒（sync=ok/bad/none）、声音引擎在播的声道数（active）。</li>
 *   <li>{@code playcheck [容差]}：按乐器统计从 playstart 起真正交给声音引擎的 Music Maker 声音个数，
 *       与计划里“从开头到现在（墙钟）起音的提示数”比较；每件乐器都必须出现且差 ≤ 容差（默认 2）。</li>
 * </ul>
 */
final class PlaybackCommands {
    private static final Pattern ENGINE_SOUNDS = Pattern.compile("Sounds: (\\d+)/");

    private static BlockPos lastPos;
    private static PlaybackSource lastSource;
    private static PlaybackPlan lastPlan;
    private static long startNanos;
    /** 声音事件位置 → 乐器编号（第一次用时从 Music Maker 乐器表建）。 */
    private static Map<ResourceLocation, Integer> soundToInstrument;

    private PlaybackCommands() {
    }

    static String start(Minecraft mc, String[] a, Map<ResourceLocation, Integer> counts) throws Exception {
        if (a.length < 6) {
            throw new IllegalArgumentException("usage: playstart <sample> <dx> <dy> <dz> <ins0> [ins1 ...]");
        }
        Score score = SampleScores.get(a[1]);
        int dx = Integer.parseInt(a[2]), dy = Integer.parseInt(a[3]), dz = Integer.parseInt(a[4]);
        int[] ins = new int[a.length - 5];
        for (int i = 0; i < ins.length; i++) {
            ins[i] = Integer.parseInt(a[5 + i]);
        }
        String r = WorldCommands.onServer(mc, sp -> {
            BlockPos pos = sp.blockPosition().offset(dx, dy, dz);
            java.util.UUID id = PlaybackServer.start(sp.serverLevel(), pos, score, ins, null);
            lastPos = pos;
            lastSource = PlaybackSource.block(sp.serverLevel().dimension(), pos);
            return "pos=" + pos.toShortString() + " id=" + id + " ticks=" + PlaybackServer.elapsedTicks(sp.serverLevel(), pos);
        });
        lastPlan = PlaybackPlan.of(score, ins);
        startNanos = System.nanoTime();
        counts.clear();
        return r + " cues=" + lastPlan.size() + " duration=" + lastPlan.durationSeconds();
    }

    static String stop(Minecraft mc) throws Exception {
        if (lastPos == null) {
            throw new IllegalStateException("no playstart yet");
        }
        BlockPos pos = lastPos;
        return WorldCommands.onServer(mc, sp -> "stopped=" + PlaybackServer.stop(sp.serverLevel(), pos));
    }

    /** 客户端 + 服务端的事实。 */
    static Map<String, String> facts(Minecraft mc) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        for (String kv : PlaybackClient.debugInfo().split(" ")) {
            int eq = kv.indexOf('=');
            m.put(kv.substring(0, eq), kv.substring(eq + 1));
        }
        double clientPos = lastSource == null ? -1 : PlaybackClient.positionAt(lastSource);
        m.put("clientPlaying", lastSource != null && PlaybackClient.isPlaying(lastSource) ? "yes" : "no");
        BlockPos pos = lastPos;
        long ticks = pos == null ? -1 : WorldCommands.onServer(mc, sp -> PlaybackServer.elapsedTicks(sp.serverLevel(), pos));
        m.put("serverPlaying", ticks >= 0 ? "yes" : "no");
        m.put("serverPos", ticks < 0 ? "-1" : String.format(java.util.Locale.ROOT, "%.2f", ticks / 20.0));
        m.put("clientPos", String.format(java.util.Locale.ROOT, "%.2f", clientPos));
        m.put("sync", ticks < 0 || clientPos < 0 ? "none" : Math.abs(clientPos - ticks / 20.0) < 0.3 ? "ok" : "bad");
        m.put("active", String.valueOf(activeChannels(mc)));
        // 诊断：客户端是否还有声源所在的区块、客户端玩家的方块 x
        m.put("srcChunk", pos == null || mc.level == null ? "none"
                : mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4) ? "yes" : "no");
        m.put("px", mc.player == null ? "none" : String.valueOf(mc.player.getBlockX()));
        if (pos != null) {
            m.put("server", WorldCommands.onServer(mc, sp -> "spx=" + sp.getBlockX() + ",tracked="
                    + sp.serverLevel().getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(pos), false)
                    .contains(sp)));
        }
        m.put("viewCenter", clientViewCenter(mc));
        return m;
    }

    /** 客户端区块缓存的视野中心（反射，只在开发环境的名字下有效）。 */
    private static String clientViewCenter(Minecraft mc) {
        if (mc.level == null) {
            return "none";
        }
        try {
            Object cache = mc.level.getChunkSource();
            java.lang.reflect.Field f = cache.getClass().getDeclaredField("storage");
            f.setAccessible(true);
            Object st = f.get(cache);
            java.lang.reflect.Field fx = st.getClass().getDeclaredField("viewCenterX");
            java.lang.reflect.Field fz = st.getClass().getDeclaredField("viewCenterZ");
            fx.setAccessible(true);
            fz.setAccessible(true);
            return fx.get(st) + "," + fz.get(st);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "?";
        }
    }

    static int activeChannels(Minecraft mc) {
        Matcher mt = ENGINE_SOUNDS.matcher(mc.getSoundManager().getDebugString());
        return mt.find() ? Integer.parseInt(mt.group(1)) : -1;
    }

    /** 声音事件位置对应的乐器编号；不是 Music Maker 乐器的音返回 null。 */
    static Integer instrumentOf(ResourceLocation sound) {
        if (soundToInstrument == null) {
            Map<ResourceLocation, Integer> m = new HashMap<>();
            for (int i = 0; i < MusicMakerInstruments.count(); i++) {
                IItemInstrument ins = MusicMakerInstruments.get(i);
                for (int midi = IItemInstrument.MIN_NOTE; midi < IItemInstrument.MIN_NOTE + IItemInstrument.TOTAL_NOTES; midi++) {
                    IItemInstrument.InsSound s = ins.getSound(midi);
                    if (s != null) {
                        m.putIfAbsent(s.sound().getLocation(), i);
                    }
                }
            }
            soundToInstrument = m;
        }
        return soundToInstrument.get(sound);
    }

    /** 每件乐器：实际起音数 vs 计划里到现在应起的数。 */
    static String check(Map<ResourceLocation, Integer> counts, int tolerance) {
        if (lastPlan == null) {
            throw new IllegalStateException("no playstart yet");
        }
        double elapsed = (System.nanoTime() - startNanos) / 1e9;
        Map<Integer, Integer> expected = new TreeMap<>();
        for (PlaybackPlan.Cue c : lastPlan.cues()) {
            expected.putIfAbsent(c.instrument(), 0);
            if (c.onSeconds() < elapsed) {
                expected.merge(c.instrument(), 1, Integer::sum);
            }
        }
        Map<Integer, Integer> actual = new TreeMap<>();
        int other = 0;
        for (Map.Entry<ResourceLocation, Integer> e : counts.entrySet()) {
            Integer ins = instrumentOf(e.getKey());
            if (ins == null) {
                other += e.getValue();
            } else {
                actual.merge(ins, e.getValue(), Integer::sum);
            }
        }
        StringBuilder sb = new StringBuilder(String.format(java.util.Locale.ROOT, "elapsed=%.2f", elapsed));
        StringBuilder bad = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : expected.entrySet()) {
            int exp = e.getValue(), act = actual.getOrDefault(e.getKey(), 0);
            sb.append(" ins").append(e.getKey()).append("=").append(act).append("/expected").append(exp);
            if (act == 0) {
                bad.append(" ins").append(e.getKey()).append(" never sounded;");
            } else if (Math.abs(act - exp) > tolerance) {
                bad.append(" ins").append(e.getKey()).append(" count ").append(act).append(" vs ").append(exp).append(';');
            }
        }
        for (Map.Entry<Integer, Integer> e : actual.entrySet()) {
            if (!expected.containsKey(e.getKey())) {
                bad.append(" unexpected ins").append(e.getKey()).append('=').append(e.getValue()).append(';');
            }
        }
        sb.append(" otherMusicMaker=").append(other);
        if (bad.length() > 0) {
            throw new AssertionError("playcheck failed:" + bad + " | " + sb);
        }
        return sb.toString();
    }
}
