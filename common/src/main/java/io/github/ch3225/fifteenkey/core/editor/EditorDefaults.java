package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.List;

/** 编辑器的默认值。 */
public final class EditorDefaults {
    /** 新声部的默认乐器编号（Music Maker 的第 0 件乐器）。 */
    public static final int DEFAULT_INSTRUMENT = 0;

    private EditorDefaults() {
    }

    /** 新的空声部：高音谱表、一条空旋律线。 */
    public static Part emptyPart(String name) {
        return new Part(name, DEFAULT_INSTRUMENT, StaffType.SINGLE_TREBLE, List.of(new Voice(0, List.of())));
    }

    /**
     * 空白总谱打开时的乐谱：一个没有名字的空高音谱表声部（界面按观看者的语言显示“未命名”），4/4、C 大调、♩=120，标题为空，版本 0（还没存过）。
     */
    public static Score blankScore() {
        return new Score(new ScoreMeta("", "", 0), TempoMap.constant(TempoMap.DEFAULT_BPM100), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, List.of(emptyPart("")));
    }
}
