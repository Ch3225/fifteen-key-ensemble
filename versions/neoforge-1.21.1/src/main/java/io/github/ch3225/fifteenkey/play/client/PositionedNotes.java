package io.github.ch3225.fifteenkey.play.client;

import io.github.ch3225.fifteenkey.core.play.ClickTrack;
import io.github.ch3225.fifteenkey.core.play.NoteSink;
import io.github.ch3225.fifteenkey.core.play.PartMix;
import io.github.ch3225.fifteenkey.core.stage.StageNotes;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.mm.client.MusicMakerSounds;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import xerca.xercamusic.client.NoteSound;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 在一个固定位置发声的 {@link NoteSink}（仅客户端，主线程）。用的是 Music Maker 自己音乐盒的同一套调用：
 * <ul>
 *   <li>起音：{@code IItemInstrument.getSound(音)} 取采样与音高倍率，
 *       {@code ModClient.playNote(sound, x, y, z, SoundSource.RECORDS, 音量, 音高, -1)}（经 {@link MusicMakerSounds}）：
 *       Music Maker 音乐盒用的 {@code playNoteTE} 也是 RECORDS 类别（受“唱片机 / 音符盒”音量滑块控制），
 *       区别只是它给定长度、我们给 −1（不定长，到 noteOff 再松开）。{@code NoteSound} 的衰减是 LINEAR，
 *       原版声音引擎按 max(音量, 1) × 16 格衰减到 0，所以大约 16 格外听不到（与 Music Maker 音乐盒相同）。</li>
 *   <li>松开：{@code NoteSound.stopSound()}（3 tick 淡出）。</li>
 *   <li>音量 = 力度 / 127（同 Music Maker 的 {@code NoteEvent.floatVolume}）× 这个声部的混音系数（{@link PartMix#gain}）。
 *       关着的声部（系数 0）什么都不发；混音在播放中改变（{@link #setMix}）时从下一个音起生效，
 *       刚被关掉的声部正在响的音立刻松开。节拍声（乐器 {@link ClickTrack#CLICK_INSTRUMENT}）不受混音影响。</li>
 *   <li>无效乐器、音域外（{@link MusicMakerInstruments#inRange}）、取不到声音的音跳过（之后的 noteOff 自然是空操作）。</li>
 * </ul>
 * 只交给本机的 SoundManager（每个客户端自己按服务端发来的开始消息发声，不发 Music Maker 的音符包）。
 */
final class PositionedNotes implements NoteSink {
    /** 一个正在响的音和它所属的声部（声部被关掉时按声部松开）。 */
    private record Sounding(NoteSound sound, int part) {
    }

    /** 起音的位置。实体声源每帧在推进前更新（{@link #moveTo}），所以每个音在起音那一刻的实体位置发声；已经在响的音不跟着走。 */
    private double x, y, z;
    private final Map<Integer, Sounding> playing = new HashMap<>();
    private PartMix mix = PartMix.DEFAULT;
    /** 此刻在响什么，给音乐盒的动画用。 */
    private final StageNotes stage;

    PositionedNotes(double x, double y, double z, StageNotes stage) {
        this.stage = stage;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void moveTo(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** 换混音设置：关着的声部正在响的音立刻松开，其余的音不动（音量变化从下一个音起生效）。 */
    void setMix(PartMix newMix) {
        mix = newMix == null ? PartMix.DEFAULT : newMix;
        stage.setMix(mix);
        Iterator<Sounding> it = playing.values().iterator();
        while (it.hasNext()) {
            Sounding s = it.next();
            if (!mix.enabled(s.part())) {
                s.sound().stopSound();
                stage.off(s.part(), System.nanoTime());
                it.remove();
            }
        }
    }

    PartMix mix() {
        return mix;
    }

    @Override
    public void noteOn(int cueId, int part, int instrument, int midi, int velocity) {
        if (instrument == ClickTrack.CLICK_INSTRUMENT) {
            click(midi, velocity);
            return;
        }
        float gain = mix.gain(part);
        if (gain <= 0f) {
            return; // 关着的声部（或音量 0）：什么都不发
        }
        IItemInstrument ins = MusicMakerInstruments.get(instrument);
        if (ins == null || !MusicMakerInstruments.inRange(ins, midi)) {
            return;
        }
        IItemInstrument.InsSound sound = ins.getSound(midi);
        if (sound == null) {
            return;
        }
        float volume = Math.max(0, Math.min(127, velocity)) / 127f * gain;
        NoteSound s = MusicMakerSounds.play(sound.sound(), x, y, z, SoundSource.RECORDS, volume, sound.pitch());
        if (s == null) {
            return;
        }
        Sounding old = playing.put(cueId, new Sounding(s, part));
        if (old != null) {
            old.sound().stopSound();
            stage.off(old.part(), System.nanoTime());
        }
        stage.on(part, midi, System.nanoTime());
    }

    /**
     * 节拍声（节拍器的拍子轨，乐器 = {@link ClickTrack#CLICK_INSTRUMENT}）：用 Music Maker 自己节拍器的“嗒”声
     * {@code xercamusic:tick}（它的节拍器在 BLOCKS 类别、音高 0.9–1.0 随机；我们放在 RECORDS 类别，与合奏的乐器同一个音量滑块），
     * 音高倍率 = 2^((音 − 72) / 12)：弱拍 72 → 1.0，重拍 84 → 2.0（高八度）。采样很短，不记下来，noteOff 不截断它。
     */
    private void click(int midi, int velocity) {
        SoundEvent tick = xerca.xercamusic.common.SoundEvents.TICK;
        if (tick == null) {
            return;
        }
        float pitch = (float) Math.max(0.5, Math.min(2.0, Math.pow(2, (midi - ClickTrack.NORMAL_MIDI) / 12.0)));
        float volume = Math.max(0, Math.min(127, velocity)) / 127f;
        MusicMakerSounds.play(tick, x, y, z, SoundSource.RECORDS, volume, pitch);
    }

    @Override
    public void noteOff(int cueId) {
        Sounding s = playing.remove(cueId);
        if (s != null) {
            s.sound().stopSound();
            stage.off(s.part(), System.nanoTime());
        }
    }

    /** 松开全部（CuePlayer 已经不知道的也松开）。 */
    void releaseAll() {
        for (Sounding s : playing.values()) {
            s.sound().stopSound();
        }
        playing.clear();
        stage.clear();
    }

    int sounding() {
        return playing.size();
    }
}
