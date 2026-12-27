package io.github.ch3225.fifteenkey.advance;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.core.follow.FollowRewards;
import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.library.Library;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.LibraryHandler;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.platform.Platform;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 成就（决策 #63）。单开一页“十五键合奏”，成就文件在 {@code data/fifteen_key_ensemble/advancements/main/}。
 *
 * <p>每个成就的条件都是 {@code minecraft:impossible}，由这里在服务端直接发放：不注册自定义触发器（两代 Minecraft 的
 * 触发器接口不一样，四个加载器的注册方式也不一样），成就文件里也不写 Music Maker 的物品——它的乐器清单随版本变
 * （1.2.1 有 22 件，2.0.0 有 43 件），写错一个物品名整个文件就不加载。</p>
 *
 * <p>成就是给玩家找乐子的，不防作弊。只在服务端线程调用。成就文件没加载到（被数据包去掉了）时，发放什么都不做。</p>
 */
public final class Achievements {
    public static final String ROOT = "root";
    public static final String FIRST_INSTRUMENT = "first_instrument";
    public static final String ALL_INSTRUMENTS = "all_instruments";
    public static final String VOICE_OF_GOD = "voice_of_god";
    public static final String FIRST_NOTE = "first_note";
    public static final String THREE_PARTS = "three_parts";
    public static final String SIGNED = "signed";
    public static final String TEN_SIGNED = "ten_signed";
    public static final String MUSIC_BOX_PLAY = "music_box_play";
    public static final String ENSEMBLE = "ensemble";
    public static final String QUARTET = "quartet";
    /** 拿到一张自带的曲谱（箱子、怪物、钓鱼……决策 #69；从创造栏拿也算，和乐器一样）。 */
    public static final String CLASSIC_SCORE = "classic_score";

    /**
     * “乐器收藏家”要拿到过的乐器：Music Maker 各版本都有的 21 件（注册名；成就文件里每件一个条件，名字相同）。
     * “神之声”只在沙漠神殿的战利品里出，另有一个隐藏成就，不算在这里。
     */
    static final Set<String> CLASSIC = Set.of("guitar", "lyre", "banjo", "drum", "cymbal", "drum_kit", "xylophone",
            "tubular_bell", "sansula", "violin", "cello", "flute", "saxophone", "piano", "oboe", "redstone_guitar",
            "french_horn", "bass_guitar", "trumpet", "redstone_piano", "organ");
    private static final String GOD = "god";
    private static final String MUSIC_MAKER = "xercamusic";

    /** 每隔这么多刻看一遍每个玩家的背包（拿到乐器之类的成就）。 */
    private static final int SCAN_EVERY = 40;
    /** “配器”要几个声部；“著作等身”要几首署名的曲子。 */
    private static final int PARTS_FOR_ARRANGER = 3;
    private static final int PIECES_FOR_PROLIFIC = 10;
    /** “合奏”要几位玩家一起；“四重奏”要几个参加者（人或音乐盒）。 */
    private static final int PLAYERS_FOR_ENSEMBLE = 2;
    private static final int PARTICIPANTS_FOR_QUARTET = 4;
    /** 蛋糕要在身边这么近（水平 / 上下）。 */
    private static final int CAKE_NEAR = 4;
    private static final int CAKE_NEAR_Y = 2;

    private static int ticks;

    private Achievements() {
    }

    /** 由 {@code EditorNetwork.register()} 调用一次（两端；集成服务端也在这个进程里）。 */
    public static void register() {
        Platform.onServerTickEnd(Achievements::onServerTick);
    }

    // =========================================================== 发放

    /** 发一个成就；已经有了就什么都不做。顺带发这一页的根成就（这一页就出现了）。 */
    public static void award(ServerPlayer player, String name) {
        if (!ROOT.equals(name)) {
            grant(player, ROOT, null);
        }
        grant(player, name, null);
    }

    /** 只发一个成就里的一个条件（“乐器收藏家”一件乐器一个条件）。 */
    private static void awardCriterion(ServerPlayer player, String name, String criterion) {
        grant(player, ROOT, null);
        grant(player, name, criterion);
    }

    private static void grant(ServerPlayer player, String name, @Nullable String criterion) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        Advancement advancement = server.getAdvancements().getAdvancement(new ResourceLocation(KeyboardTheme.MOD_ID, "main/" + name));
        if (advancement == null) {
            return;
        }
        AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancement);
        if (progress.isDone()) {
            return;
        }
        if (criterion != null) {
            player.getAdvancements().award(advancement, criterion);
            return;
        }
        for (String c : progress.getRemainingCriteria()) {
            player.getAdvancements().award(advancement, c);
        }
    }

    // =========================================================== 背包里有什么

    /** 每个服务端刻末尾调用。 */
    public static void onServerTick() {
        if (++ticks % SCAN_EVERY != 0) {
            return;
        }
        MinecraftServer server = Platform.currentServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            scan(player);
        }
    }

    private static void scan(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        boolean instrument = false;
        boolean ours = false;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            Item item = stack.getItem();
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (KeyboardTheme.MOD_ID.equals(id.getNamespace())) {
                ours = true;
            } else if (MusicMakerInstruments.idOf(item) >= 0) {
                instrument = true;
                if (MUSIC_MAKER.equals(id.getNamespace())) {
                    if (GOD.equals(id.getPath())) {
                        award(player, VOICE_OF_GOD);
                    } else if (CLASSIC.contains(id.getPath())) {
                        awardCriterion(player, ALL_INSTRUMENTS, id.getPath());
                    }
                }
            }
        }
        if (instrument) {
            award(player, FIRST_INSTRUMENT);
        } else if (ours) {
            award(player, ROOT);
        }
    }

    // =========================================================== 谱曲、合奏

    /**
     * 玩家在编辑器里存了一份谱子。
     *
     * @param signed 这次是署名（新署名或更新）
     */
    public static void onScoreSaved(ServerPlayer player, Score score, boolean signed) {
        if (!Library.hasNotes(score)) {
            return;
        }
        award(player, FIRST_NOTE);
        if (score.parts().size() >= PARTS_FOR_ARRANGER) {
            award(player, THREE_PARTS);
        }
        if (!signed) {
            return;
        }
        award(player, SIGNED);
        MinecraftServer server = player.getServer();
        if (server != null
                && ScoreStorage.get(server).library().list(LibraryHandler.owner(player)).size() >= PIECES_FOR_PROLIFIC) {
            award(player, TEN_SIGNED);
        }
    }

    /**
     * 节拍器让一场合奏开始了。“合奏”给参加的玩家（要和另一位玩家一起开始）；“四重奏”给参加的玩家和按节拍器的人
     * （一个人摆四只音乐盒也算）。
     *
     * @param clicker      按节拍器的人（红石触发时没有）
     * @param players      参加的玩家
     * @param participants 参加者一共几个（玩家 + 音乐盒）
     */
    public static void onEnsembleStarted(@Nullable ServerPlayer clicker, List<ServerPlayer> players, int participants) {
        if (players.size() >= PLAYERS_FOR_ENSEMBLE) {
            for (ServerPlayer p : players) {
                award(p, ENSEMBLE);
            }
        }
        if (participants >= PARTICIPANTS_FOR_QUARTET) {
            Set<ServerPlayer> everyone = new LinkedHashSet<>(players);
            if (clicker != null) {
                everyone.add(clicker);
            }
            for (ServerPlayer p : everyone) {
                award(p, QUARTET);
            }
        }
    }

    // =========================================================== 跟弹

    /** 客户端报来一遍跟弹的结算：发成就；中得够多给幸运（三档，决策 #68）；在对的场合弹完对的曲子有彩蛋。规则见 {@link FollowRewards}。 */
    public static void onFollowReport(ServerPlayer player, FollowSession.Result result) {
        if (!FollowRewards.plausible(result)) {
            return;
        }
        for (String name : FollowRewards.advancements(result)) {
            award(player, name);
        }
        int luckLevel = FollowRewards.luckLevel(result);
        if (luckLevel > 0) {
            // 不冒粒子，只在状态栏有图标。身上已经有幸运时照原版的规矩：等级高的盖过等级低的，同级留久的那个
            player.addEffect(new MobEffectInstance(MobEffects.LUCK, FollowRewards.luckTicks(result), luckLevel - 1, false, false, true));
        }
        if (FollowRewards.complete(result)) {
            FollowRewards.Egg egg = eggOf(result.title());
            if (egg != null && inScene(player, egg.scene())) {
                award(player, egg.advancement());
            }
        }
    }

    /** 按曲名找是哪一首自带的曲子，再看它有没有彩蛋；没有 = null。 */
    private static FollowRewards.Egg eggOf(String title) {
        for (PresetScores.Summary s : PresetScoreManager.summaries()) {
            if (s.title().equals(title)) {
                FollowRewards.Egg egg = FollowRewards.eggFor(s.id());
                if (egg != null) { // 别的数据包里同名的曲子排在前面时接着找
                    return egg;
                }
            }
        }
        return null;
    }

    private static boolean inScene(ServerPlayer player, FollowRewards.Scene scene) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = player.blockPosition();
        boolean overworld = level.dimension() == Level.OVERWORLD;
        return switch (scene) {
            case NETHER -> level.dimension() == Level.NETHER;
            case THUNDER -> overworld && level.isThundering();
            case RAIN -> overworld && level.isRaining();
            case NIGHT -> overworld && FollowRewards.night(level.getDayTime());
            case NIGHT_SKY -> overworld && FollowRewards.night(level.getDayTime()) && level.canSeeSky(pos.above());
            case DAWN -> overworld && FollowRewards.dawn(level.getDayTime());
            case CAKE -> cakeNear(level, pos);
            case CHERRY -> level.getBiome(pos).is(Biomes.CHERRY_GROVE);
        };
    }

    private static boolean cakeNear(ServerLevel level, BlockPos pos) {
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-CAKE_NEAR, -CAKE_NEAR_Y, -CAKE_NEAR),
                pos.offset(CAKE_NEAR, CAKE_NEAR_Y, CAKE_NEAR))) {
            BlockState state = level.getBlockState(p);
            if (state.is(Blocks.CAKE) || state.is(BlockTags.CANDLE_CAKES)) {
                return true;
            }
        }
        return false;
    }
}
