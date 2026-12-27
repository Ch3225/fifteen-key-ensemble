package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.play.PlaybackSource;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 手持演奏的自检命令（客户端主线程；碰服务端的部分经 {@link WorldCommands#onServer}）。
 *
 * <ul>
 *   <li>{@code handoff <score1|score3|score18|sheet|empty>}：服务端把一份已存储的总谱（sheet = 已写的 Music Maker 乐谱）放进副手（score3 = 旋律 钢琴 / 和声 小提琴 / 低音 大提琴，
 *       每拍一个音、16 拍、120 bpm；score1 只有旋律），挂起到客户端副手同步。</li>
 *   <li>{@code slot <n>}：选快捷栏第 n 格（0..8；与按数字键相同：客户端改选中格并发包给服务端）。</li>
 *   <li>{@code handinfo} / {@code expecthand k=v …} / {@code waithand k=v …}：事实 = state（服务端会话：none/READY/PLAYING）、
 *       serverPlaying、instruments（引擎里的乐器数组）、clientPlaying（客户端是否在以本玩家为声源发声）、clientPos、
 *       sources（客户端声源数）、screen。</li>
 *   <li>{@code handcheck <乐器> [容差]}：自 {@code sounds reset} 起这件乐器起音的个数，与 score3 / score1 的单个声部
 *       “每 0.5 秒一个音、最多 16 个”在服务端当前进度下应有的个数比较（差 ≤ 容差，默认 2），并且没有别的乐器的音。</li>
 * </ul>
 */
final class HandPlayCommands {
    private HandPlayCommands() {
    }

    static String offhand(Minecraft mc, String what) throws Exception {
        return WorldCommands.onServer(mc, sp -> {
            ItemStack stack = switch (what) {
                case "score1" -> MusicBoxCommands.score(sp.server, 1, true);
                case "score3" -> MusicBoxCommands.score(sp.server, 3, true);
                case "score18" -> MusicBoxCommands.score(sp.server, 18, true);
                case "sheet" -> MusicBoxCommands.sheet(sp.server);
                case "empty" -> ItemStack.EMPTY;
                default -> throw new IllegalArgumentException("usage: handoff <score1|score3|score18|sheet|empty>");
            };
            sp.setItemInHand(InteractionHand.OFF_HAND, stack);
            return "offhand=" + (stack.isEmpty() ? "empty" : ForgeRegistries.ITEMS.getKey(stack.getItem()) + " " + stack.getHoverName().getString());
        });
    }

    static boolean clientOffhandIs(Minecraft mc, String what) {
        if (mc.player == null) {
            return false;
        }
        ItemStack off = mc.player.getOffhandItem();
        if (what.equals("sheet")) {
            return new ResourceLocation("xercamusic", "music_sheet").equals(ForgeRegistries.ITEMS.getKey(off.getItem())) && off.hasTag();
        }
        return what.equals("empty") ? off.isEmpty()
                : new ResourceLocation("fifteen_key_ensemble", "score").equals(ForgeRegistries.ITEMS.getKey(off.getItem())) && off.hasTag();
    }

    static String selectSlot(Minecraft mc, int n) {
        if (mc.player == null || mc.getConnection() == null) {
            throw new IllegalStateException("not in a world");
        }
        if (n < 0 || n > 8) {
            throw new IllegalArgumentException("slot 0..8");
        }
        mc.player.getInventory().selected = n;
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(n));
        return "selected=" + n + " main=" + ForgeRegistries.ITEMS.getKey(mc.player.getMainHandItem().getItem());
    }

    static Map<String, String> facts(Minecraft mc) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        m.putAll(WorldCommands.onServer(mc, sp -> {
            Map<String, String> f = new LinkedHashMap<>();
            HandPlayServer.State st = HandPlayServer.state(sp);
            f.put("state", st == null ? "none" : st.name());
            f.put("serverPlaying", PlaybackServer.isPlaying(sp) ? "yes" : "no");
            int[] ins = PlaybackServer.instruments(sp);
            f.put("instruments", ins == null ? "none" : Arrays.toString(ins).replace(" ", ""));
            long t = PlaybackServer.elapsedTicks(sp);
            f.put("serverPos", t < 0 ? "-1" : String.format(java.util.Locale.ROOT, "%.2f", t / 20.0));
            return f;
        }));
        PlaybackSource src = mc.player == null || mc.level == null ? null
                : PlaybackSource.entity(mc.level.dimension(), mc.player.getId());
        m.put("clientPlaying", src != null && PlaybackClient.isPlaying(src) ? "yes" : "no");
        m.put("clientPos", src == null ? "-1" : String.format(java.util.Locale.ROOT, "%.2f", PlaybackClient.positionAt(src)));
        for (String kv : PlaybackClient.debugInfo().split(" ")) {
            int eq = kv.indexOf('=');
            m.put(kv.substring(0, eq), kv.substring(eq + 1));
        }
        m.put("screen", SelfTestRunner.screenName(mc));
        return m;
    }

    static String check(Minecraft mc, Map<ResourceLocation, Integer> counts, int instrument, int tolerance) throws Exception {
        long ticks = WorldCommands.onServer(mc, PlaybackServer::elapsedTicks);
        Map<Integer, Integer> byIns = new TreeMap<>();
        for (Map.Entry<ResourceLocation, Integer> e : counts.entrySet()) {
            Integer ins = PlaybackCommands.instrumentOf(e.getKey());
            byIns.merge(ins == null ? -1 : ins, e.getValue(), Integer::sum);
        }
        String r = "serverTicks=" + ticks + " sounded=" + byIns;
        if (ticks < 0) {
            throw new AssertionError("not playing on the server | " + r);
        }
        int expected = (int) Math.min(16, Math.floor(ticks / 20.0 / 0.5) + 1);
        int actual = byIns.getOrDefault(instrument, 0);
        r += " expected~" + expected;
        if (byIns.keySet().stream().anyMatch(k -> k != instrument)) {
            throw new AssertionError("other instruments sounded | " + r);
        }
        if (Math.abs(actual - expected) > tolerance) {
            throw new AssertionError("count " + actual + " vs " + expected + " | " + r);
        }
        return r;
    }
}
