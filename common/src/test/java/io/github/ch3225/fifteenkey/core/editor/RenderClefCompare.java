package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.PresetScores;

import java.nio.file.Path;

/**
 * 离线截图：同一个声部分别记在高音谱表、低音谱表上，用来比较哪个合适（决策 #51）。
 * 用法：java RenderClefCompare 输出目录 曲子:声部序号 …
 */
public final class RenderClefCompare {
    private RenderClefCompare() {
    }

    public static void main(String[] args) throws Exception {
        RenderEditor.setOut(Path.of(args[0]));
        for (int i = 1; i < args.length; i++) {
            String[] a = args[i].split(":");
            int part = Integer.parseInt(a[1]);
            RenderEditor.Scene s = RenderStaffSwitch.open(a[0], part);
            s.clickCenter(s.ui.side.staffTreble.rect);
            s.frame(-1, -1);
            s.save("cmp_" + a[0] + "_" + part + "_treble", -1, -1);
            s.clickCenter(s.ui.side.staffBass.rect);
            s.frame(-1, -1);
            s.save("cmp_" + a[0] + "_" + part + "_bass", -1, -1);
        }
    }
}
