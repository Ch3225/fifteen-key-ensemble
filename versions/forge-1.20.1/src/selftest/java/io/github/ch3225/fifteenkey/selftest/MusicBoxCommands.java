package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlock;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxBlockEntity;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxMenu;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRules;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxStaging;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxScreen;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 合奏音乐盒的自检命令（客户端主线程；碰服务端的部分经 {@link WorldCommands#onServer}）。
 *
 * <ul>
 *   <li>{@code boxplace <dx> <dy> <dz>}：在玩家所在方块 + 偏移处放一个合奏音乐盒（朝向 = 玩家水平朝向，与玩家放置相同）。</li>
 *   <li>{@code boxopen}：真实的右键方块路径（客户端 {@code MultiPlayerGameMode.useItemOn}，点上表面），之后用 {@code waitscreen MusicBoxScreen} 等界面。</li>
 *   <li>{@code boxput <格> <score3|score18|sheet|empty|物品id>}：服务端直接改方块格子（打开着的界面会同步）。
 *       score3：三个声部（旋律 钢琴 14 / 和声 小提琴 9 / 低音 大提琴 10，每拍一个音，16 拍）；score18：18 个声部；
 *       sheet：已写的 Music Maker 乐谱（数据写进 MusicManager，预览乐器 吉他 0）。</li>
 *   <li>{@code boxslot <菜单格号>}：返回该格中心的 GUI 坐标（给 move / click 用）。</li>
 *   <li>{@code boxorig <dx> <dy> <dz> <朝向>}：放一个装着乐谱和小提琴的 Music Maker 原版音乐盒（测接替）；{@code boxpower on|off}：盒子下放 / 拿走红石块。</li>
 *   <li>{@code boxinfo} / {@code expectbox k=v …}：serverPlaying、statePlaying（方块状态）、status（服务端状态码）、clientStatus（界面同步到的）、
 *       loop / clientLoop、sync / clientSync（两个开关）、
 *       usable、slots（各格物品）。</li>
 *   <li>{@code soundset [乐器 …]}：自 {@code sounds reset} 起真正交给声音引擎的 Music Maker 声音，按乐器归类后的集合必须正好是这些乐器。</li>
 * </ul>
 */
final class MusicBoxCommands {
    private static BlockPos boxPos;

    private MusicBoxCommands() {
    }

    static String place(Minecraft mc, String[] a) throws Exception {
        int dx = Integer.parseInt(a[1]), dy = Integer.parseInt(a[2]), dz = Integer.parseInt(a[3]);
        return WorldCommands.onServer(mc, sp -> {
            BlockPos pos = sp.blockPosition().offset(dx, dy, dz);
            Direction facing = sp.getDirection();
            sp.serverLevel().setBlock(pos, MusicBoxRegistry.BLOCK.get().defaultBlockState()
                    .setValue(MusicBoxBlock.FACING, facing), Block.UPDATE_ALL);
            boxPos = pos;
            return "pos=" + pos.toShortString() + " facing=" + facing;
        });
    }

    /**
     * {@code boxorig <dx> <dy> <dz> <朝向>}：在玩家所在方块 + 偏移处放一个 Music Maker 原版音乐盒（朝向 north/south/east/west），
     * 用它自己的公开方法放进一张已写乐谱和一把小提琴；之后 {@code boxopen} 右键的就是它（走接替路径）。
     */
    static String placeOriginal(Minecraft mc, String[] a) throws Exception {
        int dx = Integer.parseInt(a[1]), dy = Integer.parseInt(a[2]), dz = Integer.parseInt(a[3]);
        Direction facing = Direction.byName(a[4]);
        if (facing == null || facing.getAxis().isVertical()) {
            throw new IllegalArgumentException("facing must be north/south/east/west");
        }
        return WorldCommands.onServer(mc, sp -> {
            BlockPos pos = sp.blockPosition().offset(dx, dy, dz);
            var state = xerca.xercamusic.common.block.Blocks.MUSIC_BOX.get().defaultBlockState()
                    .setValue(xerca.xercamusic.common.block.BlockMusicBox.FACING, facing);
            sp.serverLevel().setBlock(pos, state, Block.UPDATE_ALL);
            if (!(sp.serverLevel().getBlockEntity(pos) instanceof xerca.xercamusic.common.tile_entity.TileEntityMusicBox te)) {
                throw new IllegalStateException("no original music box entity at " + pos);
            }
            te.setSheetStack(sheet(sp.server), true);
            te.setInstrument(ForgeRegistries.ITEMS.getValue(new ResourceLocation("xercamusic", "violin")));
            boxPos = pos;
            return "pos=" + pos.toShortString() + " block=" + ForgeRegistries.BLOCKS.getKey(sp.serverLevel().getBlockState(pos).getBlock())
                    + " sheet=" + name(te.getSheetStack()) + " instrument=" + te.getInstrument();
        });
    }

    /** {@code boxpower on|off}：在音乐盒正下方放 / 拿走一个红石块（替换地面方块；off 时换成石头）。 */
    static String power(Minecraft mc, String[] a) throws Exception {
        boolean on = a.length > 1 && a[1].equalsIgnoreCase("on");
        BlockPos pos = requirePos();
        return WorldCommands.onServer(mc, sp -> {
            BlockPos below = pos.below();
            sp.serverLevel().setBlock(below, on ? net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState()
                    : net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            return "below=" + ForgeRegistries.BLOCKS.getKey(sp.serverLevel().getBlockState(below).getBlock())
                    + " signal=" + sp.serverLevel().hasNeighborSignal(pos);
        });
    }

    static String open(Minecraft mc) {
        if (boxPos == null || mc.player == null || mc.gameMode == null) {
            throw new IllegalStateException("no boxplace yet / not in a world");
        }
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(boxPos).add(0, 0.5, 0), Direction.UP, boxPos, false);
        InteractionResult r = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        return "result=" + r;
    }

    static String put(Minecraft mc, String[] a) throws Exception {
        int slot = Integer.parseInt(a[1]);
        String what = a[2];
        BlockPos pos = requirePos();
        return WorldCommands.onServer(mc, sp -> {
            MinecraftServer server = sp.server;
            ItemStack stack = switch (what) {
                case "score2" -> score(server, 2, true);
                case "score3" -> score(server, 3, true);
                case "score18" -> score(server, 18, true);
                // 单声部（钢琴 14）、3 拍 = 1.5 秒的短谱：循环 / 暂停自检用
                case "scoreshort" -> score(server, 1, true, 3);
                // 物品上有 id、存储里却没有这份总谱（读不出来，看状态码 4）
                case "scoremissing" -> score(server, 3, false);
                case "sheet" -> sheet(server);
                case "empty" -> ItemStack.EMPTY;
                default -> {
                    if (what.startsWith("preset:")) {
                        // preset:<命名空间>:<名字>：创造栏里的预置物品，在服务端实例化成存好的总谱（lane PU）
                        ItemStack ps = new ItemStack(io.github.ch3225.fifteenkey.score.ScoreRegistry.SCORE.get());
                        ps.getOrCreateTag().putString(io.github.ch3225.fifteenkey.score.ScoreItem.KEY_PRESET, what.substring(7));
                        io.github.ch3225.fifteenkey.score.ScoreItem.ensureStored(ps, server);
                        yield ps;
                    }
                    Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(what));
                    if (item == null || item == Items.AIR) {
                        throw new IllegalArgumentException("unknown item " + what);
                    }
                    yield new ItemStack(item);
                }
            };
            if (!(sp.serverLevel().getBlockEntity(pos) instanceof MusicBoxBlockEntity be)) {
                throw new IllegalStateException("no music box at " + pos);
            }
            be.inventory().setItem(slot, stack);
            return "slot" + slot + "=" + name(stack);
        });
    }

    /** 菜单格中心的 GUI 坐标。 */
    static double[] slotCenter(Minecraft mc, int index) {
        if (!(mc.screen instanceof MusicBoxScreen s)) {
            throw new IllegalStateException("music box screen is not open");
        }
        Slot slot = s.getMenu().getSlot(index);
        return new double[]{s.getGuiLeft() + slot.x + 8, s.getGuiTop() + slot.y + 8};
    }

    private static int countStaging(MusicBoxBlockEntity be) {
        int n = 0;
        for (int i = 0; i < MusicBoxStaging.SIZE; i++) {
            if (!be.staging().getItem(i).isEmpty()) {
                n++;
            }
        }
        return n;
    }

    /** 18 个声部的音量 / 开关，如 "100,50,100off,…"（与界面同步到的 clientMix 同格式）。 */
    private static String mixString(MusicBoxBlockEntity be) {
        StringBuilder sb = new StringBuilder();
        for (int p = 0; p < MusicBoxRules.MAX_PARTS; p++) {
            sb.append(p == 0 ? "" : ",").append(be.partVolume(p)).append(be.partEnabled(p) ? "" : "off");
        }
        return sb.toString();
    }

    private static String mixString(PartMix mix) {
        StringBuilder sb = new StringBuilder();
        for (int p = 0; p < MusicBoxRules.MAX_PARTS; p++) {
            boolean in = p < mix.size();
            sb.append(p == 0 ? "" : ",").append(in ? mix.volumePercent(p) : PartMix.MAX_PERCENT)
                    .append(!in || mix.enabled(p) ? "" : "off");
        }
        return sb.toString();
    }

    private static MusicBoxScreen screenOf(Minecraft mc) {
        if (!(mc.screen instanceof MusicBoxScreen s)) {
            throw new IllegalStateException("music box screen is not open");
        }
        return s;
    }

    /** {@code boxslider <声部从1起> <百分数>} 的点击位置（该声部必须在当前页上）。 */
    static double[] sliderPoint(Minecraft mc, int part, int percent) {
        MusicBoxScreen s = screenOf(mc);
        if (!s.rowVisible(part)) {
            throw new IllegalStateException("part " + part + " row is not visible (page " + s.getMenu().page() + ")");
        }
        return s.sliderPoint(part, percent);
    }

    /** 开关中心（声部从 1 起，必须在当前页上）。 */
    static double[] switchPoint(Minecraft mc, int part) {
        MusicBoxScreen s = screenOf(mc);
        if (!s.rowVisible(part)) {
            throw new IllegalStateException("part " + part + " row is not visible (page " + s.getMenu().page() + ")");
        }
        return s.switchCenter(part);
    }

    /** {@code boxpage <页>}：翻到第几页（从 0 起）。 */
    static String page(Minecraft mc, int page) {
        MusicBoxScreen s = screenOf(mc);
        s.showPage(page);
        return "page=" + s.getMenu().page() + "/" + s.getMenu().pageCount();
    }

    /** 控制按钮（0 播放 1 暂停 2 停止 3 循环 4 同步）中心的 GUI 坐标。 */
    static double[] buttonCenter(Minecraft mc, int index) {
        if (!(mc.screen instanceof MusicBoxScreen s)) {
            throw new IllegalStateException("music box screen is not open");
        }
        return new double[]{s.getGuiLeft() + MusicBoxMenu.BUTTON_X + index * MusicBoxMenu.BUTTON_STEP + 10,
                s.getGuiTop() + MusicBoxMenu.BUTTON_Y + 10};
    }

    /** 按钮名 → 编号。 */
    static int buttonIndex(String name) {
        return switch (name) {
            case "play" -> 0;
            case "pause" -> 1;
            case "stop" -> 2;
            case "loop" -> 3;
            case "sync" -> 4;
            default -> throw new IllegalArgumentException("button: play | pause | stop | loop | sync");
        };
    }

    static Map<String, String> facts(Minecraft mc) throws Exception {
        BlockPos pos = requirePos();
        Map<String, String> m = WorldCommands.onServer(mc, sp -> {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("serverPlaying", PlaybackServer.isPlaying(sp.serverLevel(), pos) ? "yes" : "no");
            var st = sp.serverLevel().getBlockState(pos);
            f.put("block", String.valueOf(ForgeRegistries.BLOCKS.getKey(st.getBlock())));
            f.put("facing", st.hasProperty(MusicBoxBlock.FACING) ? st.getValue(MusicBoxBlock.FACING).getName() : "none");
            f.put("statePlaying", st.hasProperty(MusicBoxBlock.PLAYING) && st.getValue(MusicBoxBlock.PLAYING) ? "yes" : "no");
            if (sp.serverLevel().getBlockEntity(pos) instanceof MusicBoxBlockEntity be) {
                f.put("status", String.valueOf(be.status()));
                f.put("loop", be.isLoop() ? "yes" : "no");
                f.put("sync", be.isSync() ? "yes" : "no");
                f.put("pausedTicks", String.valueOf(be.pausedTicks()));
                f.put("serverLooping", PlaybackServer.isLooping(sp.serverLevel(), pos) ? "yes" : "no");
                f.put("posTicks", String.valueOf(PlaybackServer.positionTicks(sp.serverLevel(), pos)));
                f.put("powering", st.hasProperty(MusicBoxBlock.POWERING) && st.getValue(MusicBoxBlock.POWERING) ? "yes" : "no");
                f.put("usable", String.valueOf(MusicBoxRules.usableSlots(be.inventory().getItem(0))));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < MusicBoxRules.SLOT_COUNT; i++) {
                    ItemStack s = be.inventory().getItem(i);
                    if (!s.isEmpty()) {
                        sb.append(sb.length() == 0 ? "" : ",").append(i).append(':').append(name(s));
                    }
                }
                f.put("slots", sb.toString());
                // 暂存区各格物品（格号:物品）、方块里存的每个声部音量 / 开关（只列到 18 个声部里非默认的）
                StringBuilder stg = new StringBuilder();
                for (int i = 0; i < MusicBoxStaging.SIZE; i++) {
                    ItemStack s = be.staging().getItem(i);
                    if (!s.isEmpty()) {
                        stg.append(stg.length() == 0 ? "" : ",").append(i).append(':').append(name(s));
                    }
                }
                f.put("staging", stg.toString());
                f.put("stagingCount", String.valueOf(countStaging(be)));
                f.put("mix", mixString(be));
                PartMix engine = PlaybackServer.mix(sp.serverLevel(), pos);
                f.put("engineMix", engine == null ? "none" : mixString(engine));
            }
            return f;
        });
        if (mc.screen instanceof MusicBoxScreen s) {
            m.put("page", String.valueOf(s.getMenu().page()));
            StringBuilder cm = new StringBuilder();
            StringBuilder cs = new StringBuilder();
            for (int p = 1; p <= MusicBoxRules.MAX_PARTS; p++) {
                if (p > 1) {
                    cm.append(',');
                }
                cm.append(s.getMenu().partVolume(p)).append(s.getMenu().partEnabled(p) ? "" : "off");
            }
            for (int i = 0; i < MusicBoxStaging.SIZE; i++) {
                ItemStack st = s.getMenu().getSlot(MusicBoxMenu.STAGING_START + i).getItem();
                if (!st.isEmpty()) {
                    cs.append(cs.length() == 0 ? "" : ",").append(i).append(':').append(name(st));
                }
            }
            m.put("clientMix", cm.toString());
            m.put("clientStaging", cs.toString());
        } else {
            m.put("page", "none");
        }
        m.put("clientStatus", mc.screen instanceof MusicBoxScreen s ? String.valueOf(s.getMenu().status()) : "none");
        m.put("clientLoop", mc.screen instanceof MusicBoxScreen s ? (s.getMenu().loop() ? "yes" : "no") : "none");
        m.put("clientSync", mc.screen instanceof MusicBoxScreen s ? (s.getMenu().sync() ? "yes" : "no") : "none");
        io.github.ch3225.fifteenkey.play.PlaybackSource src = io.github.ch3225.fifteenkey.play.PlaybackSource.block(
                mc.level == null ? null : mc.level.dimension(), pos);
        m.put("clientLoopTicks", mc.level == null ? "none" : String.valueOf(
                io.github.ch3225.fifteenkey.play.client.PlaybackClient.loopTicksAt(src)));
        m.put("clientPass", mc.level == null ? "none" : String.valueOf(
                io.github.ch3225.fifteenkey.play.client.PlaybackClient.passAt(src)));
        return m;
    }

    /**
     * {@code onsetgaps <最少个数> <间隔ms> <容差ms>}：自 sounds reset 起的 Music Maker 起音（同一时刻 30 ms 内的算一拍）
     * 至少这么多拍，相邻两拍的间隔都在 间隔 ± 容差 内（循环接缝处也一样）。
     */
    static String onsetGaps(java.util.List<MetronomeCommands.Onset> log, String[] a) {
        int min = Integer.parseInt(a[1]);
        double gap = Double.parseDouble(a[2]), tol = Double.parseDouble(a[3]);
        java.util.List<Long> beats = new ArrayList<>();
        for (MetronomeCommands.Onset o : log) {
            if (o.isClick()) {
                continue;
            }
            if (beats.isEmpty() || (o.nanos() - beats.get(beats.size() - 1)) / 1e6 > 30) {
                beats.add(o.nanos());
            }
        }
        StringBuilder gaps = new StringBuilder();
        double worst = 0;
        for (int i = 1; i < beats.size(); i++) {
            double g = (beats.get(i) - beats.get(i - 1)) / 1e6;
            worst = Math.max(worst, Math.abs(g - gap));
            gaps.append(String.format(java.util.Locale.ROOT, "%.0f ", g));
        }
        String r = "beats=" + beats.size() + " gapsMs=[" + gaps.toString().trim() + "] worstDeviationMs="
                + String.format(java.util.Locale.ROOT, "%.0f", worst);
        if (beats.size() < min || worst > tol) {
            throw new AssertionError("onsetgaps failed (min " + min + ", " + gap + "±" + tol + "): " + r);
        }
        return r;
    }

    /** {@code onsetcount <最少> <最多>}：自 sounds reset 起的 Music Maker 起音个数（不含节拍声）在范围内。 */
    static String onsetCount(java.util.List<MetronomeCommands.Onset> log, String[] a) {
        int n = 0;
        for (MetronomeCommands.Onset o : log) {
            if (!o.isClick()) {
                n++;
            }
        }
        int lo = Integer.parseInt(a[1]), hi = Integer.parseInt(a[2]);
        if (n < lo || n > hi) {
            throw new AssertionError("onsetcount " + n + " not in [" + lo + ", " + hi + "]");
        }
        return "onsets=" + n;
    }

    /** 自 sounds reset 起响过的乐器集合必须正好是 want。 */
    static String soundSet(Map<ResourceLocation, Integer> counts, String[] a) {
        TreeSet<Integer> want = new TreeSet<>();
        for (int i = 1; i < a.length; i++) {
            want.add(Integer.parseInt(a[i]));
        }
        Map<Integer, Integer> byIns = new TreeMap<>();
        int other = 0;
        for (Map.Entry<ResourceLocation, Integer> e : counts.entrySet()) {
            Integer ins = PlaybackCommands.instrumentOf(e.getKey());
            if (ins == null) {
                other += e.getValue();
            } else {
                byIns.merge(ins, e.getValue(), Integer::sum);
            }
        }
        String r = "sounded=" + byIns + " otherMusicMaker=" + other;
        if (!byIns.keySet().equals(want)) {
            throw new AssertionError("instrument set " + byIns.keySet() + " != expected " + want + " | " + r);
        }
        return r;
    }

    /** 记一个声音实例的音量：按乐器归类，留最大值与个数。 */
    static void recordVolume(Map<Integer, double[]> vols, ResourceLocation loc, float volume) {
        Integer ins = PlaybackCommands.instrumentOf(loc);
        if (ins == null) {
            return;
        }
        double[] v = vols.computeIfAbsent(ins, k -> new double[]{0, 0});
        v[0] = Math.max(v[0], volume);
        v[1]++;
    }

    static String soundVolInfo(Map<Integer, double[]> vols) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, double[]> e : vols.entrySet()) {
            sb.append(sb.length() == 0 ? "" : " ").append(e.getKey()).append(":max=")
                    .append(String.format(java.util.Locale.ROOT, "%.3f", e.getValue()[0])).append(",n=")
                    .append((int) e.getValue()[1]);
        }
        return "volumes=[" + sb + "]";
    }

    static String soundVolCmp(Map<Integer, double[]> vols, String[] a) {
        double[] x = vols.get(Integer.parseInt(a[1])), y = vols.get(Integer.parseInt(a[2]));
        if (x == null || y == null || y[0] <= 0) {
            throw new AssertionError("soundvolcmp: missing sounds | " + soundVolInfo(vols));
        }
        double pct = x[0] / y[0] * 100.0;
        double lo = Double.parseDouble(a[3]), hi = Double.parseDouble(a[4]);
        String r = String.format(java.util.Locale.ROOT, "ratio=%.1f%% | ", pct) + soundVolInfo(vols);
        if (pct < lo || pct > hi) {
            throw new AssertionError("soundvolcmp " + pct + " not in [" + lo + ", " + hi + "] | " + r);
        }
        return r;
    }

    private static BlockPos requirePos() {
        if (boxPos == null) {
            throw new IllegalStateException("no boxplace yet");
        }
        return boxPos;
    }

    private static String name(ItemStack s) {
        return s.isEmpty() ? "empty" : String.valueOf(ForgeRegistries.ITEMS.getKey(s.getItem()));
    }

    /** n 个声部的总谱（存进 ScoreStorage），每拍一个四分音符、16 拍，120 bpm（8 秒）。前三个声部：旋律 / 和声 / 低音。 */
    static ItemStack score(MinecraftServer server, int n, boolean store) {
        return score(server, n, store, 16);
    }

    /** 同上，但只有 beats 拍。 */
    static ItemStack score(MinecraftServer server, int n, boolean store, int beats) {
        String[] names = {"Melody", "Harmony", "Bass"};
        int[] ins = {14, 9, 10};
        int[] base = {72, 64, 48};
        List<Part> parts = new ArrayList<>();
        ListTag itemParts = new ListTag();
        for (int p = 0; p < n; p++) {
            String name = p < names.length ? names[p] : "Part " + (p + 1);
            int instrument = p < ins.length ? ins[p] : p % 22;
            int root = p < base.length ? base[p] : 60;
            List<Event> events = new ArrayList<>();
            int[] steps = {0, 2, 4, 5, 7, 5, 4, 2};
            for (int b = 0; b < beats; b++) {
                events.add(ChordEvent.of(b * 480, 480, 90, root + steps[b % steps.length]));
            }
            parts.add(new Part(name, instrument, p == 2 ? StaffType.SINGLE_BASS : StaffType.SINGLE_TREBLE,
                    List.of(new Voice(0, events))));
            CompoundTag t = new CompoundTag();
            t.putString(ScoreItem.PART_NAME, name);
            t.putInt(ScoreItem.PART_INS, instrument);
            t.putInt(ScoreItem.PART_NOTES, events.size());
            itemParts.add(t);
        }
        UUID id = UUID.randomUUID();
        String title = "Box test " + n;
        // 3 拍的短谱用 3/4 拍号，正好写满一小节（否则播放长度会算到 4/4 的小节末尾 = 2 秒）
        TimeSigMap sigs = beats == 3
                ? new TimeSigMap(List.of(new TimeSigMap.Change(0, 3, 4))) : TimeSigMap.COMMON;
        Score score = new Score(new ScoreMeta(title, "SelfTest", 1), TempoMap.constant(12000), sigs,
                KeySigMap.C_MAJOR, parts);
        if (store && !ScoreStorage.get(server).save(id, score)) {
            throw new IllegalStateException("cannot save the test score");
        }
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, 1);
        tag.putString(ScoreItem.KEY_TITLE, title);
        tag.putInt(ScoreItem.KEY_BPS, 8);
        tag.put(ScoreItem.KEY_PARTS, itemParts);
        ItemStack stack = new ItemStack(ScoreRegistry.SCORE.get());
        stack.setTag(tag);
        return stack;
    }

    /** 已写的 Music Maker 乐谱：8 个八分音符（数据写进 MusicManager），预览乐器 吉他 0。 */
    static ItemStack sheet(MinecraftServer server) {
        UUID id = UUID.randomUUID();
        List<NoteEvent> notes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            notes.add(new NoteEvent((byte) (60 + i), (short) (i * 4), (byte) 80, (byte) 4));
        }
        MusicManager.setMusicData(id, 1, notes, server);
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putInt("ver", 1);
        t.putByte("bps", (byte) 8);
        t.putString("title", "Sheet test");
        t.putByte("prevIns", (byte) 0);
        t.putInt("generation", 1);
        t.putString("author", "SelfTest");
        ItemStack s = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation("xercamusic", "music_sheet")));
        s.setTag(t);
        return s;
    }
}
