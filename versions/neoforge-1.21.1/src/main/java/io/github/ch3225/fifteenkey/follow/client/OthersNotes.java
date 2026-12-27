package io.github.ch3225.fifteenkey.follow.client;

import net.minecraft.client.resources.sounds.SoundInstance;
import io.github.ch3225.fifteenkey.core.follow.FollowHost;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import xerca.xercamusic.client.NoteSound;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 听附近别的玩家用乐器弹了哪些音（仅客户端，主线程）。十五键界面开着时才听。
 *
 * <p>Music Maker 收到别人的音符包后直接放一个 {@link NoteSound}，没有别的通知，所以从声音反查：
 * 每件乐器的每个音 =（采样，音高倍率），两样都对上就是那个音；声音就放在弹的人身上，所以离得最近的玩家就是弹的人。</p>
 */
public final class OthersNotes {
    /** 一个音听起来是什么。 */
    private record Sample(ResourceLocation sound, float pitch) {
    }

    /** 每个（采样，音高倍率）是哪个按键编号；第一次用到时建，乐器表不会变。 */
    private static Map<Sample, Integer> keys;

    /** 正在听的那一个（十五键界面开着时）；声音事件由平台层转给 {@link #onPlaySound}。 */
    private static OthersNotes listening;

    private final double range;
    private final List<Heard> heard = new ArrayList<>();

    /** 听到的一个音，和是谁弹的（认不出 = null）。 */
    private record Heard(NoteSound sound, Player player) {
    }

    OthersNotes(double range) {
        this.range = range;
    }

    void start() {
        listening = this;
    }

    void stop() {
        if (listening == this) {
            listening = null;
        }
    }

    /** 声音刚要开始放。这时采样还没定下来（{@code getPitch} 不能用），先记下，等 {@link #take} 时再查。 */
    public static void onPlaySound(SoundInstance sound) {
        if (listening != null) {
            listening.hear(sound);
        }
    }

    private void hear(SoundInstance sound) {
        Player me = Minecraft.getInstance().player;
        // 音乐盒的音在 RECORDS 类别；自己弹的音就在自己的坐标上放，分毫不差
        if (me == null || !(sound instanceof NoteSound note) || note.getSource() != SoundSource.PLAYERS
                || note.getX() == (float) me.getX() && note.getZ() == (float) me.getZ()
                || me.distanceToSqr(note.getX(), note.getY(), note.getZ()) > range * range) {
            return;
        }
        heard.add(new Heard(note, playerAt(me, note)));
    }

    /** 站在这个声音那里（2 格以内）的玩家，不算自己。 */
    private static Player playerAt(Player me, NoteSound note) {
        Player best = null;
        double nearest = 4;
        for (Player p : me.level().players()) {
            double d = p == me ? nearest : p.distanceToSqr(note.getX(), note.getY(), note.getZ());
            if (d < nearest) {
                nearest = d;
                best = p;
            }
        }
        return best;
    }

    /** 上次问过之后听到的音。 */
    List<FollowHost.Played> take() {
        if (heard.isEmpty()) {
            return List.of();
        }
        List<FollowHost.Played> out = new ArrayList<>();
        for (Heard h : heard) {
            NoteSound n = h.sound();
            // getSound() 是 null = 没真正放出来的（例如声音引擎没开）
            Integer key = n.getSound() == null ? null : keys().get(new Sample(n.getLocation(), n.getPitch()));
            if (key != null) {
                out.add(h.player() == null ? new FollowHost.Played("?", "?", key)
                        : new FollowHost.Played(h.player().getStringUUID(), h.player().getGameProfile().getName(), key));
            }
        }
        heard.clear();
        return out;
    }

    private static Map<Sample, Integer> keys() {
        if (keys == null) {
            keys = new HashMap<>();
            for (int i = 0; i < MusicMakerInstruments.count(); i++) {
                IItemInstrument ins = MusicMakerInstruments.get(i);
                for (int key = 0; key < IItemInstrument.TOTAL_NOTES; key++) {
                    IItemInstrument.InsSound s = ins.getSound(IItemInstrument.MIN_NOTE + key);
                    if (s != null) {
                        keys.put(new Sample(s.sound().getLocation(), s.pitch()), key);
                    }
                }
            }
        }
        return keys;
    }
}
