package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.TestPaths;
import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 把预置乐谱的所有声部排成 PNG（GUI 缩放 3，页宽 420；声部自上而下 = 旋律、和声、低音）。
 * 用法：java RenderPresets [输出目录=D:\tmp\PS\out] [图集 png]
 */
public final class RenderPresets {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "D:\\tmp\\PS\\out");
        Path atlas = args.length > 1 ? Path.of(args[1]) : TestPaths.glyphAtlas();
        Files.createDirectories(out);
        LayoutParams p = LayoutParams.defaults(RenderSamples.PAGE_W);
        RenderState plain = RenderState.plain(EngraveTheme.light());
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            PageLayout[] ls = new PageLayout[s.parts().size()];
            for (int i = 0; i < ls.length; i++) ls[i] = Engraver.layout(Notator.notate(s, i, 0), p);
            RenderSamples.render(out.resolve(id + ".png"), atlas, plain, ls);
        }
    }
}
