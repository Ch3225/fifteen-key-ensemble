package io.github.ch3225.fifteenkey.musicbox;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 合奏音乐盒的同步（决策 #16）：界面按钮和红石的入口。
 *
 * <p>这里的方法<b>会带动同伴</b>：被操作的盒子勾了同步时，周围放着同一首曲子的盒子跟着一起动作：
 * 播放、暂停、停止、拖进度、循环开关，以及播放速度的 − / + 和回到原速（只带动也停在开头的同伴；一起开始播放时用发起者的速度）。
 * {@link MusicBoxBlockEntity} 上的 play / pause / stop / setLoop / setTempo <b>只管自己</b>——节拍器合奏、自然播完、内容变化
 * 这些不是玩家对一组盒子的操作，走那些方法。同伴也只调那些方法，所以不会一层层传下去。</p>
 *
 * <p>只在操作发生的那一刻扫描周围，不常驻记录分组：盒子可以随时搬动、换谱。</p>
 */
public final class MusicBoxSync {
    /** 同伴的范围（方块中心距离）：两个盒子相距这么远时，站在中间的玩家两个都听得到。 */
    public static final double RANGE = 32;

    private MusicBoxSync() {
    }

    /** 播放按钮。自己开始成功后，同伴在同一个 tick 从同一个进度开始（含前面的空小节），循环开关和播放速度也照自己的。 */
    static void play(MusicBoxBlockEntity box) {
        if (!(box.getLevel() instanceof ServerLevel level) || box.isPlaying()
                || box.play() != MusicBoxBlockEntity.StartResult.STARTED) {
            return;
        }
        long at = PlaybackServer.elapsedTicks(level, box.getBlockPos());
        forPeers(box, peer -> peer.startAlong(at, box.isLoop(), box.tempo()));
    }

    /** 暂停按钮。 */
    static void pause(MusicBoxBlockEntity box) {
        if (!box.isPlaying()) {
            return;
        }
        box.pause();
        forPeers(box, MusicBoxBlockEntity::pause);
    }

    /** 停止按钮。 */
    static void stop(MusicBoxBlockEntity box) {
        box.stop();
        forPeers(box, MusicBoxBlockEntity::stop);
    }

    /** 拖进度。自己在放时同伴从同一个进度一起放，否则同伴停在同一小节。 */
    static void seek(MusicBoxBlockEntity box, int measure) {
        box.seek(measure);
        if (box.isPlaying() && box.getLevel() instanceof ServerLevel level) {
            long at = PlaybackServer.elapsedTicks(level, box.getBlockPos());
            forPeers(box, peer -> peer.startAlong(at, box.isLoop(), box.tempo()));
        } else {
            forPeers(box, peer -> peer.seek(measure));
        }
    }

    /** 循环按钮。同伴要一起改，否则第一遍放完后就错开了。 */
    static void setLoop(MusicBoxBlockEntity box, boolean loop) {
        box.setLoop(loop);
        forPeers(box, peer -> peer.setLoop(loop));
    }

    /** 速度的 − / +。自己改成了，同伴（也停在开头的）改成一样的。 */
    static void stepTempo(MusicBoxBlockEntity box, int direction, boolean fine) {
        if (box.stepTempo(direction, fine)) {
            forPeers(box, peer -> peer.setTempo(box.tempo()));
        }
    }

    /** 回到原速。 */
    static void resetTempo(MusicBoxBlockEntity box) {
        if (box.setTempo(0)) {
            forPeers(box, peer -> peer.setTempo(0));
        }
    }

    /** 红石上升沿：在播放就暂停，否则播放。 */
    static void playPause(MusicBoxBlockEntity box) {
        if (box.isPlaying()) {
            pause(box);
        } else {
            play(box);
        }
    }

    /**
     * box 勾了同步时，对每个同伴执行 action。同伴 = 范围内、区块已加载、有能用的乐器、总谱内容相同的另一个盒子
     * （按内容而不是 id：从创造栏拿两次同一首曲子，id 不同；比的是没改过速度的原谱，速度调得不一样也是同伴）。
     */
    private static void forPeers(MusicBoxBlockEntity box, Consumer<MusicBoxBlockEntity> action) {
        if (!box.isSync() || !(box.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Score music = box.storedScore();
        if (music == null) {
            return;
        }
        for (BlockEntity other : blockEntitiesNear(level, Vec3.atCenterOf(box.getBlockPos()), RANGE)) {
            if (other != box && other instanceof MusicBoxBlockEntity peer
                    && MusicBoxRules.hasSomethingToPlay(peer.inventory())) {
                Score theirs = peer.storedScore();
                if (theirs != null && music.sameMusic(theirs)) {
                    action.accept(peer);
                    box.muteRedstone();
                    peer.muteRedstone();
                }
            }
        }
    }

    /** center 周围 range 格内（已加载的区块里）的方块实体。不加载区块。节拍器找参加者也用它。 */
    public static List<BlockEntity> blockEntitiesNear(ServerLevel level, Vec3 center, double range) {
        List<BlockEntity> out = new ArrayList<>();
        int r = (int) Math.ceil(range);
        int x0 = ((int) Math.floor(center.x) - r) >> 4, x1 = ((int) Math.floor(center.x) + r) >> 4;
        int z0 = ((int) Math.floor(center.z) - r) >> 4, z1 = ((int) Math.floor(center.z) + r) >> 4;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!be.isRemoved() && Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(center) <= range * range) {
                        out.add(be);
                    }
                }
            }
        }
        return out;
    }
}
