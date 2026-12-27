package io.github.ch3225.fifteenkey.core.engrave;

import io.github.ch3225.fifteenkey.core.TestPaths;
import io.github.ch3225.fifteenkey.core.engrave.offline.Java2DScoreCanvas;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.Score;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 离线渲染样例 PNG（GUI 缩放 3，纸色背景，页宽 420 GUI 像素）。
 * 用法：java RenderSamples [输出目录=D:\tmp\V] [图集 png]
 */
public final class RenderSamples {
    static final int PAPER = 0xFFF6F3EA;
    static final float PAGE_W = 420f;

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "D:\\tmp\\V");
        Path atlas = args.length > 1 ? Path.of(args[1]) : TestPaths.glyphAtlas();
        LayoutParams p = LayoutParams.defaults(PAGE_W);
        RenderState plain = RenderState.plain(EngraveTheme.light());

        render(out.resolve("01_twinkle.png"), atlas, plain, layout(Samples.twinkle(), 1, p));
        PageLayout feat = layout(Samples.features(), 1, p);
        render(out.resolve("02_features.png"), atlas, plain, feat);
        render(out.resolve("03_grand.png"), atlas, plain, layout(Samples.grand(), 1, p));
        render(out.resolve("04_chords.png"), atlas, plain, layout(Samples.chords(), 1, p));
        render(out.resolve("05_keys.png"), atlas, plain, layout(Samples.keySharps(), 1, p),
                layout(Samples.keyFlats(), 1, p));
        render(out.resolve("06_meters.png"), atlas, plain, layout(Samples.meters(), 1, p));
        render(out.resolve("07_extremes.png"), atlas, plain, layout(Samples.extremes(), 1, p));
        render(out.resolve("08_long_note.png"), atlas, plain, layout(Samples.longNote(), 1, p));
        render(out.resolve("09_legacy.png"), atlas, plain, layout(Samples.legacy(), 1, p));
        render(out.resolve("10_many.png"), atlas, plain, layout(Samples.many(24), 1, p));

        // 11：样例 2 + 预览音符 + 两个选中符头 + 播放线
        Set<HeadKey> sel = Set.of(new HeadKey(0, 0, 72), new HeadKey(0, 1920 + 1200, 78));
        Ghost ghost = new Ghost(0, 1920 * 2 + 960, -1, new NotatedValue(NotatedValue.EIGHTH, 1), Accidental.FLAT);
        RenderState rich = new RenderState(EngraveTheme.light(), sel, ghost, 1920 + 960 + 120);
        render(out.resolve("11_interactive.png"), atlas, rich, feat);

        render(out.resolve("12_empty.png"), atlas, plain, layout(Samples.empty(), 4, p));
        render(out.resolve("13_tuplets.png"), atlas, plain, layout(Samples.tuplets(), 1, p));
        System.out.println("done: " + out);
    }

    static PageLayout layout(Score s, int minMeasures, LayoutParams p) {
        NotatedPart np = Samples.notate(s, minMeasures);
        return Engraver.layout(np, p);
    }

    static void render(Path png, Path atlas, RenderState st, PageLayout... layouts) throws Exception {
        float h = 0;
        for (PageLayout l : layouts) h += l.height();
        int gh = (int) Math.ceil(h);
        Java2DScoreCanvas c = new Java2DScoreCanvas((int) PAGE_W, gh, 3, atlas, null);
        c.fill(0, 0, (int) PAGE_W, gh, PAPER);
        float y = 0;
        for (PageLayout l : layouts) {
            l.draw(c, 0, y, y, y + l.height(), st);
            y += l.height();
        }
        c.save(png);
        List<String> info = new ArrayList<>();
        for (PageLayout l : layouts) info.add(l.systemCount() + " systems/" + l.measureCount() + " measures");
        System.out.println(png.getFileName() + ": " + info);
    }
}
