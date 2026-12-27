package io.github.ch3225.fifteenkey.core.edit;

/**
 * 指向一个音：某声部某旋律线上、起点为 tick 的和弦里音高为 midi 的那个音。
 *
 * @param part  声部下标
 * @param voice 旋律线下标（{@code Part.voices} 中的下标，不是谱表号）
 * @param tick  所在事件的起始 tick
 * @param midi  MIDI 音高
 */
public record NoteRef(int part, int voice, int tick, int midi) {
    /** 所在事件。 */
    public EventRef event() {
        return new EventRef(part, voice, tick);
    }

    /** 换成另一个音高（同一事件）。 */
    public NoteRef withMidi(int newMidi) {
        return new NoteRef(part, voice, tick, newMidi);
    }
}
