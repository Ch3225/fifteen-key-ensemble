package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.metronome.MetronomeBlock;
import io.github.ch3225.fifteenkey.metronome.MetronomeBlockEntity;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.metronome.MetronomeServer;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.play.PlaybackSource;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 合奏节拍器的自检命令（客户端主线程；碰服务端的部分经 {@link WorldCommands#onServer}）。
 *
 * <ul>
 *   <li>{@code mtplace <dx> <dy> <dz>}：在玩家所在方块 + 偏移处放一台合奏节拍器，正面朝向玩家。</li>
 *   <li>{@code mtuse [sneak]}：真实的右键方块路径（客户端 {@code useItemOn}，点上表面）；{@code sneak} 时先按下潜行
 *       （客户端状态 + 发潜行包），点完松开。</li>
 *   <li>{@code mtlook}：玩家转身看向节拍器（服务端 tp … facing，截图用）。</li>
 *   <li>{@code mtinfo} / {@code expectmt k=v …} / {@code waitmt k=v …}：running（服务端是否在运行）、stateRunning（方块状态）、
 *       participants、leadIn（预备拍 tick）、timeline（秒）、clicks（演奏中打拍子的设置）、serverClick / clientClick（拍子轨在服务端 /
 *       本客户端是否在播）、hand（本玩家的手持演奏会话）、notice（最近的节拍器提示键）。</li>
 *   <li>{@code mtonsets countin <拍数> [最大差 ms]}：自 {@code sounds reset} 起交给声音引擎的声音：第一个乐器音之前的节拍声个数必须 = 拍数、
 *       其中重拍（音高 2.0）正好 1 个；各乐器第一个音的时刻之差（spread）≤ 最大差（默认 60 ms）；并报告预备拍实测长度。</li>
 *   <li>{@code mtonsets clicks <最少> [最多]}：自 {@code sounds reset} 起的节拍声个数在范围内。</li>
 * </ul>
 */
final class MetronomeCommands {
    /** 一次交给声音引擎的 Music Maker 声音。 */
    record Onset(long nanos, ResourceLocation sound, float pitch) {
        boolean isClick() {
            return sound.getPath().equals("tick");
        }
    }

    private static BlockPos metronomePos;
    private static java.lang.reflect.Field pitchField;

    private MetronomeCommands() {
    }

    /**
     * 声音实例上设的音高倍率。{@code PlaySoundEvent} 时声音还没 resolve，{@code getPitch()} 会空指针，
     * 所以直接读 {@code AbstractSoundInstance.pitch} 字段（开发环境的名字；读不到时 NaN）。
     */
    static float rawPitch(net.minecraft.client.resources.sounds.SoundInstance s) {
        try {
            if (pitchField == null) {
                pitchField = net.minecraft.client.resources.sounds.AbstractSoundInstance.class.getDeclaredField("pitch");
                pitchField.setAccessible(true);
            }
            return s instanceof net.minecraft.client.resources.sounds.AbstractSoundInstance ? pitchField.getFloat(s) : Float.NaN;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Float.NaN;
        }
    }

    static String place(Minecraft mc, String[] a) throws Exception {
        int dx = Integer.parseInt(a[1]), dy = Integer.parseInt(a[2]), dz = Integer.parseInt(a[3]);
        return WorldCommands.onServer(mc, sp -> {
            BlockPos pos = sp.blockPosition().offset(dx, dy, dz);
            // 与玩家放置相同：facing = 放置者面朝的方向（从玩家看向方块），模型正面朝向放置者
            Direction facing = dx == 0 && dz == 0 ? sp.getDirection() : Direction.getNearest(dx, 0, dz);
            sp.serverLevel().setBlock(pos, MetronomeRegistry.BLOCK.get().defaultBlockState()
                    .setValue(MetronomeBlock.FACING, facing), Block.UPDATE_ALL);
            metronomePos = pos;
            return "pos=" + pos.toShortString() + " facing=" + facing;
        });
    }

    static String use(Minecraft mc, boolean sneak) {
        BlockPos pos = requirePos();
        if (mc.player == null || mc.gameMode == null || mc.getConnection() == null) {
            throw new IllegalStateException("not in a world");
        }
        if (sneak) {
            mc.player.setShiftKeyDown(true);
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
        }
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.4, 0), Direction.UP, pos, false);
        InteractionResult r = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        if (sneak) {
            mc.player.setShiftKeyDown(false);
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
        }
        return "result=" + r + (sneak ? " (sneaking)" : "");
    }

    /** 客户端直接把视角转向节拍器（玩家的朝向以客户端为准，之后随移动包同步给服务端）。 */
    static String look(Minecraft mc) {
        BlockPos pos = requirePos();
        if (mc.player == null) {
            throw new IllegalStateException("not in a world");
        }
        Vec3 d = Vec3.atCenterOf(pos).subtract(mc.player.getEyePosition());
        float yaw = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.yRotO = yaw;
        mc.player.xRotO = pitch;
        mc.player.setYHeadRot(yaw);
        return String.format(Locale.ROOT, "yaw=%.1f pitch=%.1f", yaw, pitch);
    }

    static Map<String, String> facts(Minecraft mc) throws Exception {
        BlockPos pos = requirePos();
        Map<String, String> m = WorldCommands.onServer(mc, sp -> {
            Map<String, String> f = new LinkedHashMap<>();
            var level = sp.serverLevel();
            f.put("running", MetronomeServer.isRunning(level, pos) ? "yes" : "no");
            var st = level.getBlockState(pos);
            f.put("stateRunning", st.hasProperty(MetronomeBlock.RUNNING) && st.getValue(MetronomeBlock.RUNNING) ? "yes" : "no");
            f.put("participants", String.valueOf(MetronomeServer.participantCount(level, pos)));
            f.put("leadIn", String.valueOf(MetronomeServer.leadInTicks(level, pos)));
            long t = MetronomeServer.timelineTicks(level, pos);
            f.put("timeline", t == Long.MIN_VALUE ? "none" : String.format(Locale.ROOT, "%.2f", t / 20.0));
            f.put("clicks", level.getBlockEntity(pos) instanceof MetronomeBlockEntity be && be.clicksDuringPiece() ? "on" : "off");
            f.put("serverClick", PlaybackServer.isPlaying(level, pos) ? "yes" : "no");
            HandPlayServer.State hs = HandPlayServer.state(sp);
            f.put("hand", hs == null ? "none" : hs.name());
            BlockPos ready = MetronomeServer.readyAt(sp);
            f.put("readyAt", ready == null ? "none" : ready.equals(pos) ? "this" : ready.toShortString());
            String n = MetronomeServer.lastNotice(sp);
            f.put("notice", n == null ? "none" : n.substring(n.lastIndexOf('.') + 1));
            return f;
        });
        PlaybackSource src = mc.level == null ? null : PlaybackSource.block(mc.level.dimension(), pos);
        m.put("clientClick", src != null && PlaybackClient.isPlaying(src) ? "yes" : "no");
        return m;
    }

    /** want 里不符的项；全符时 null。 */
    static String mismatch(Map<String, String> facts, String[] want) {
        StringBuilder bad = new StringBuilder();
        for (String kv : want) {
            int eq = kv.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("expects key=value pairs: " + kv);
            }
            String k = kv.substring(0, eq), v = kv.substring(eq + 1);
            if (!v.equals(facts.get(k))) {
                bad.append(' ').append(k).append(": expected ").append(v).append(" but was ").append(facts.get(k));
            }
        }
        return bad.length() == 0 ? null : bad.toString();
    }

    static String onsets(List<Onset> log, String[] a) {
        String mode = a.length > 1 ? a[1] : "countin";
        int clicks = 0;
        for (Onset o : log) {
            if (o.isClick()) {
                clicks++;
            }
        }
        if (mode.equals("clicks")) {
            int min = Integer.parseInt(a[2]);
            int max = a.length > 3 ? Integer.parseInt(a[3]) : Integer.MAX_VALUE;
            String r = "clicks=" + clicks + " sounds=" + log.size();
            if (clicks < min || clicks > max) {
                throw new AssertionError("click count " + clicks + " not in [" + min + ", " + max + "] | " + r);
            }
            return r;
        }
        int beats = Integer.parseInt(a[2]);
        double maxSpread = a.length > 3 ? Double.parseDouble(a[3]) : 60;
        if (log.isEmpty()) {
            throw new AssertionError("no sounds since 'sounds reset'");
        }
        long t0 = log.get(0).nanos();
        Long firstClick = null;
        Map<Integer, Long> firstByInstrument = new TreeMap<>();
        for (Onset o : log) {
            if (o.isClick()) {
                if (firstClick == null) {
                    firstClick = o.nanos();
                }
                continue;
            }
            Integer ins = PlaybackCommands.instrumentOf(o.sound());
            firstByInstrument.putIfAbsent(ins == null ? -1 : ins, o.nanos());
        }
        if (firstClick == null || firstByInstrument.isEmpty()) {
            throw new AssertionError("need clicks and instrument sounds: clicks=" + clicks + " instruments=" + firstByInstrument.keySet());
        }
        long firstNote = firstByInstrument.values().stream().min(Long::compare).orElseThrow();
        long lastFirst = firstByInstrument.values().stream().max(Long::compare).orElseThrow();
        int before = 0, accents = 0;
        StringBuilder pitches = new StringBuilder();
        for (Onset o : log) {
            if (o.isClick() && o.nanos() < firstNote) {
                before++;
                if (o.pitch() > 1.5f) {
                    accents++;
                }
                pitches.append(pitches.length() == 0 ? "" : ",").append(String.format(Locale.ROOT, "%.1f", o.pitch()));
            }
        }
        StringBuilder firsts = new StringBuilder();
        for (Map.Entry<Integer, Long> e : firstByInstrument.entrySet()) {
            firsts.append(firsts.length() == 0 ? "" : ",").append(e.getKey()).append('@')
                    .append(String.format(Locale.ROOT, "%.0f", (e.getValue() - t0) / 1e6));
        }
        double spreadMs = (lastFirst - firstNote) / 1e6;
        double countInMs = (firstNote - firstClick) / 1e6;
        String r = String.format(Locale.ROOT, "clicksBeforeMusic=%d accents=%d pitches=[%s] firstOnsetMs={%s} spreadMs=%.1f countInMs=%.0f",
                before, accents, pitches, firsts, spreadMs, countInMs);
        if (firstClick > firstNote) {
            throw new AssertionError("an instrument sounded before the first click | " + r);
        }
        if (before != beats || accents != 1) {
            throw new AssertionError("expected " + beats + " count-in clicks with 1 accent | " + r);
        }
        if (spreadMs > maxSpread) {
            throw new AssertionError("first onsets spread " + spreadMs + " ms > " + maxSpread + " | " + r);
        }
        return r;
    }

    private static BlockPos requirePos() {
        if (metronomePos == null) {
            throw new IllegalStateException("no mtplace yet");
        }
        return metronomePos;
    }
}
