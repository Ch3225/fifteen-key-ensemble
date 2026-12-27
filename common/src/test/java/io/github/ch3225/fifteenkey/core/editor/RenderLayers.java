package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线截图：一行改成两行时按层分（决策 #52）——主旋律在上面一行，低音区的和声在下面一行；只有一层的不分。
 * 用法：java [-Dfifteen_key_ensemble.langDir=…] RenderLayers [输出目录]
 */
public final class RenderLayers {
    private RenderLayers() {
    }

    /** 把一首预置曲的几个声部写到同一行上（每个声部一条旋律线），像一张把两只手写在一起的乐谱。 */
    static Score onOneStaff(String preset, String name, int... parts) {
        Score s = PresetScores.get(preset);
        List<Voice> voices = new ArrayList<>();
        for (int p : parts) {
            for (Voice v : s.parts().get(p).voices()) {
                voices.add(new Voice(0, v.events()));
            }
        }
        Part first = s.parts().get(parts[0]);
        Part merged = new Part(name, first.defaultInstrument(), StaffType.SINGLE_TREBLE, voices);
        return new Score(s.meta(), s.tempo(), s.timeSigs(), s.keySigs(), List.of(merged));
    }

    static void beforeAndAfter(String file, Score score) throws Exception {
        RenderEditor.Scene s = new RenderEditor.Scene(score, 854, 480, 2);
        s.frame(-1, -1);
        s.save(file + "_1_one_staff", -1, -1);
        s.clickCenter(s.ui.side.staffGrand.rect);
        s.frame(-1, -1);
        s.save(file + "_2_two_staves", -1, -1);
    }

    public static void main(String[] args) throws Exception {
        RenderEditor.setOut(Path.of(args.length > 0 ? args[0] : "D:\\tmp\\U"));
        // (1) 小星星：旋律和低音写在同一行 → 点“两行”，旋律在上、低音在下
        beforeAndAfter("layers_a_twinkle", onOneStaff("twinkle", "Melody + Bass", 0, 4));
        // (2) 土耳其进行曲：两只手写在同一行（右手常弹八度，左手有时升到中央 C 以上）
        beforeAndAfter("layers_b_turkish", onOneStaff("turkish_march", "Both hands", 0, 1));
        // (3) 铃儿响叮当的伴奏原来写在一行上的样子：低音单音和和弦轮流出现
        Score jingle = PresetScores.get("jingle_bells");
        int acc = 0;
        for (int i = 0; i < jingle.parts().size(); i++) {
            if (jingle.parts().get(i).staffType() == StaffType.GRAND) {
                acc = i;
            }
        }
        beforeAndAfter("layers_c_jingle", io.github.ch3225.fifteenkey.core.edit.ScoreOps.setStaffType(
                new Score(jingle.meta(), jingle.tempo(), jingle.timeSigs(), jingle.keySigs(), List.of(jingle.parts().get(acc))), 0, StaffType.SINGLE_TREBLE));
        // (4) 只有一条旋律：点“两行”，一个音都不挪，下面一行空着
        Score tune = PresetScores.get("auld_lang_syne");
        beforeAndAfter("layers_d_single_line", new Score(tune.meta(), tune.tempo(), tune.timeSigs(), tune.keySigs(), List.of(tune.parts().get(0))));
    }
}
