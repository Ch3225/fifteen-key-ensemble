package io.github.ch3225.fifteenkey.follow.client;

import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.core.play.Speed;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.handplay.HandPlay;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 十五键界面跟弹的数据来源（仅客户端；每打开一个十五键界面建一个）。
 * 每帧调用：只查内存，比较总谱内容只在第一次见到时做。
 */
public final class FollowSources implements FollowHost {
    /** 能跟弹的合奏音乐盒的最远距离（方块中心到玩家）。 */
    private static final double BOX_RANGE = 16;
    /** 这么久还没拿到手里的总谱就算取不到（其间 5 秒重发过一次；之后仍照常重试，拿到了就恢复）。 */
    private static final long HAND_TIMEOUT_NANOS = 6_000_000_000L;

    private final int instrument;
    private final OthersNotes others = new OthersNotes(BOX_RANGE);

    /** 见过的曲子（键 → 总谱），以及每份总谱（id/版本）属于哪一首。 */
    private final Map<String, Score> pieces = new HashMap<>();
    private final Map<String, String> pieceKeys = new HashMap<>();

    private UUID handId;
    private int handVersion;
    private String handScoreKey;
    private String handKey;
    private long handAskedNanos;

    /** instrumentItem：打开这个界面的乐器物品（手持的或乐器方块对应的）。 */
    public FollowSources(Object instrumentItem) {
        this.instrument = instrumentItem instanceof Item item ? MusicMakerInstruments.idOf(item) : -1;
    }

    /** 界面打开时调用（窗口大小变了会再调用一次，没有影响）。 */
    public void open() {
        others.start();
    }

    /** 界面关闭时调用。 */
    public void close() {
        others.stop();
    }

    @Override
    public List<Played> playedByOthers() {
        return others.take();
    }

    @Override
    public List<Box> boxes() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return List.of();
        }
        // 只认合奏音乐盒：节拍器的拍子轨也是方块声源
        List<Box> out = new ArrayList<>();
        for (PlaybackClient.BlockSource s : PlaybackClient.blockSources(player.getX(), player.getY(), player.getZ(),
                BOX_RANGE, p -> mc.level.getBlockState(p).is(MusicBoxRegistry.BLOCK.get()))) {
            // 归类用原谱；同一首曲子换了速度，时间全变了，算另一个来源
            String key = FollowHost.keyAtTempo(pieceKey(s), s.tempo());
            if (out.stream().noneMatch(b -> b.key().equals(key))) {
                boolean slowed = s.score() != null && Speed.slowed(s.score(), s.tempo());
                out.add(new Box(key, title(s.score()), s.played(), s.seconds(), s.loopSeconds(), slowed));
            }
        }
        return out;
    }

    /** 同一首曲子（内容相同）的键相同，不管是哪个盒子、哪份总谱：同步播放的几个盒子只算一项，走动时也不会换来换去。 */
    private String pieceKey(PlaybackClient.BlockSource s) {
        String known = pieceKeys.get(s.scoreKey());
        if (known != null) {
            return known;
        }
        if (s.score() == null) {
            return "box:" + s.scoreKey(); // 还没收到，先不归类
        }
        String key = pieces.entrySet().stream().filter(e -> e.getValue().sameMusic(s.score()))
                .map(Map.Entry::getKey).findFirst().orElse("box:" + s.scoreKey());
        pieces.putIfAbsent(key, s.score());
        pieceKeys.put(s.scoreKey(), key);
        return key;
    }

    @Override
    public Hand hand() {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        ItemStack stack = player.getOffhandItem();
        UUID id = HandPlay.scoreIdOf(stack); // 空白 / 还没存储的总谱：null
        if (id == null) {
            handId = null;
            return null;
        }
        CompoundTag tag = ItemNbt.get(stack);
        int version = tag.getInt(ScoreItem.KEY_VER); // id 非空时 tag 一定存在
        if (!id.equals(handId) || version != handVersion) {
            handId = id;
            handVersion = version;
            handScoreKey = PlaybackClient.scoreKey(id, version);
            handKey = "hand:" + handScoreKey;
            handAskedNanos = System.nanoTime();
        }
        Score score = PlaybackClient.cachedScore(handScoreKey);
        boolean failed = false;
        if (score == null) {
            PlaybackClient.requestScore(id, version, handScoreKey);
            failed = PlaybackClient.isUndecodable(handScoreKey)
                    || System.nanoTime() - handAskedNanos > HAND_TIMEOUT_NANOS;
        }
        String title = score != null ? title(score) : title(tag.getString(ScoreItem.KEY_TITLE));
        return new Hand(handKey, title, score, failed);
    }

    @Override
    public int instrument() {
        return instrument;
    }

    @Override
    public void followResult(io.github.ch3225.fifteenkey.core.follow.FollowSession.Result result) {
        io.github.ch3225.fifteenkey.advance.FollowReport.send(result);
    }

    /**
     * 曲终的音效（决策 #71）：只在自己的客户端放，不带位置，音量跟“玩家”那一类走。三档各一个声音
     * （{@code fifteen_key_ensemble:finale_1} ~ {@code finale_3}），只写在 sounds.json 里，客户端按名字就能放，不用注册声音事件。
     */
    @Override
    public void finaleSound(int tier, float pitch) {
        Minecraft.getInstance().getSoundManager().play(new net.minecraft.client.resources.sounds.SimpleSoundInstance(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(io.github.ch3225.fifteenkey.core.KeyboardTheme.MOD_ID, "finale_" + tier),
                net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, pitch,
                net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom(), false, 0,
                net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true));
    }

    private static String title(Score score) {
        return title(score == null ? "" : score.meta().title());
    }

    private static String title(String title) {
        return title.isEmpty() ? I18n.get("fifteen_key_ensemble.score.untitled") : title;
    }
}
