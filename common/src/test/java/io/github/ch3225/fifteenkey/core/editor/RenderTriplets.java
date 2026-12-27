package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.PresetScores;

/** 三连音的截图：java RenderTriplets 输出目录。 */
public final class RenderTriplets {
    private RenderTriplets() {
    }

    public static void main(String[] args) throws Exception {
        RenderEditor.setOut(java.nio.file.Path.of(args[0]));
        RenderEditor.Scene s = new RenderEditor.Scene(EditorDefaults.blankScore(), 640, 360, 3);
        s.mode(EditorMode.INSERT);
        s.ui.setDuration(NotatedValue.EIGHTH);
        s.ui.toggleTriplet();
        int[][] notes = {{0, 4}, {160, 5}, {320, 6}, {480, 7}, {640, 6}, {800, 5}, {960, 9}, {1280, 8}, {1600, 2}};
        for (int[] n : notes) place(s, n[0], n[1]);
        s.ui.setDuration(NotatedValue.QUARTER);
        for (int[] n : new int[][]{{1920, 1}, {2240, 2}, {2560, 3}, {2880, 8}, {3520, 9}}) place(s, n[0], n[1]);
        s.ui.setDuration(NotatedValue.SIXTEENTH);
        for (int t = 3840; t < 4320; t += 80) place(s, t, 3 + (t / 80) % 4);
        s.ui.toggleTriplet();
        s.ui.setDuration(NotatedValue.QUARTER);
        place(s, 4320, 4);
        s.ui.setDuration(NotatedValue.EIGHTH);
        s.ui.toggleTriplet();
        float[] p = s.ui.paper.pointFor(5120 + 480, 0, 6);
        s.save("triplet_editor", Math.round(p[0]) + 1, Math.round(p[1]));
        RenderEditor.Scene w = new RenderEditor.Scene(PresetScores.get("wedding_march"), 640, 360, 3);
        w.save("triplet_wedding", -1, -1);
        RenderEditor.Scene small = new RenderEditor.Scene(PresetScores.get("wedding_march"), 427, 240, 3);
        small.mode(EditorMode.INSERT);
        small.save("triplet_small", -1, -1);
    }

    private static void place(RenderEditor.Scene s, int tick, int pos) throws Exception {
        float[] p = s.ui.paper.pointFor(tick, 0, pos);
        s.click(p[0] + 1, p[1], 0);
    }
}
