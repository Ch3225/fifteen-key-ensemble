package io.github.ch3225.fifteenkey.mm.client;

import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import xerca.xercamusic.client.ClientStuff;
import xerca.xercamusic.client.NoteSound;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.HashMap;
import java.util.Map;

/**
 * 编辑器的本地试听（仅客户端）。用的是 Music Maker 乐器界面（GuiInstrument）同样的调用：
 * <ul>
 *   <li>起音：{@code IItemInstrument.getSound(音)} 取采样和音高倍率，{@code ClientStuff.playNote(sound, x, y, z, 音量, 音高)}
 *       （lengthTicks = −1：不定长，响到松开或采样结束）在玩家位置播放。它只交给本机的 SoundManager，
 *       不发 SingleNotePacket，所以别的玩家听不到（GuiInstrument 另外发包是为了让别人听到，我们不发）。</li>
 *   <li>松开：{@code NoteSound.stopSound()}，与 GuiInstrument.stopSound 相同（3 tick 淡出）。</li>
 *   <li>音量 = 力度 / 127（与 Music Maker 的 NoteEvent.floatVolume 相同）。</li>
 * </ul>
 * 只在客户端主线程使用。
 */
public final class PreviewSounds {
    private final Map<Integer, NoteSound> playing = new HashMap<>();

    private static int key(int instrumentId, int midi) {
        return instrumentId * 256 + midi;
    }

    /** 起音；无效乐器、音域外、取不到声音时什么都不做。同一个音已在响时先松开。 */
    public void noteOn(int instrumentId, int midi, int velocity) {
        IItemInstrument ins = MusicMakerInstruments.get(instrumentId);
        if (ins == null || !MusicMakerInstruments.inRange(ins, midi)) {
            return;
        }
        IItemInstrument.InsSound sound = ins.getSound(midi);
        if (sound == null) {
            return;
        }
        noteOff(instrumentId, midi);
        Vec3 pos = listenerPos();
        float volume = Math.max(0, Math.min(127, velocity)) / 127f;
        NoteSound s = ClientStuff.playNote(sound.sound(), pos.x, pos.y, pos.z, volume, sound.pitch());
        playing.put(key(instrumentId, midi), s);
    }

    /** 松开一个音。 */
    public void noteOff(int instrumentId, int midi) {
        NoteSound s = playing.remove(key(instrumentId, midi));
        if (s != null) {
            s.stopSound();
        }
    }

    /** 松开全部。 */
    public void allNotesOff() {
        for (NoteSound s : playing.values()) {
            s.stopSound();
        }
        playing.clear();
    }

    private static Vec3 listenerPos() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null) {
            return player.position();
        }
        return mc.gameRenderer.getMainCamera().getPosition();
    }
}
