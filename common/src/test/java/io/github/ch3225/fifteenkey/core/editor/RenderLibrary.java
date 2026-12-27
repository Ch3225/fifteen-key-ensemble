package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.ScoreOps;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 离线截图：编辑器里的“曲库”和“署名”（决策 #47、#48）。
 * 用法：java [-Dfifteen_key_ensemble.langDir=…] RenderLibrary [输出目录=D:\tmp\U]
 */
public final class RenderLibrary {
    private RenderLibrary() {
    }

    static UUID id(int n) {
        return new UUID(0, n);
    }

    static LibraryView.Entry e(int n, String title, int rev, int parts) {
        return new LibraryView.Entry(id(n), title, rev, parts, true);
    }

    static final List<LibraryView.Entry> FOUR = List.of(e(1, "小星星变奏", 3, 2), e(2, "雨夜", 1, 1), e(3, "Canon in D（四重奏）", 2, 4),
            e(4, "生日歌", 1, 1));

    static LibraryView view(boolean signed, UUID update, String updateTitle, List<LibraryView.Entry> pieces) {
        return new LibraryView(true, signed, signed ? "Alex" : "", update, updateTitle, 20, pieces);
    }

    static int[] center(UiRect r) {
        return new int[]{r.x() + r.w() / 2, r.y() + r.h() / 2};
    }

    public static void main(String[] args) throws Exception {
        RenderEditor.setOut(Path.of(args.length > 0 ? args[0] : "D:\\tmp\\U"));

        // (1) 没署名的谱子：下方栏右边是“曲库 4/20”“署名”“保存”，鼠标停在“署名”上
        {
            RenderEditor.Scene s = new RenderEditor.Scene(UiFixtures.twinkle(), 640, 360, 3);
            s.env.host.library = view(false, null, "", FOUR);
            s.frame(-1, -1);
            int[] m = center(s.ui.bottom.sign.rect);
            s.save("lib1_buttons", m[0], m[1]);
        }
        // (2) 还没写东西的总谱：打开曲库，鼠标停在一首上（点它 = 取出）
        {
            RenderEditor.Scene s = new RenderEditor.Scene(EditorDefaults.blankScore(), 640, 360, 3);
            s.env.host.library = view(false, null, "", FOUR);
            s.frame(-1, -1);
            s.clickCenter(s.ui.bottom.library.rect);
            int[] m = center(s.ui.libraryPopup().rowRect(2));
            s.save("lib2_take", m[0], m[1]);
        }
        // (3) 从自己曲库里的一首改出来的：点“署名”先问“更新 / 另出一版”
        {
            RenderEditor.Scene s = new RenderEditor.Scene(ScoreOps.setTitle(UiFixtures.twinkle(), "小星星变奏"), 640, 360, 3);
            s.env.host.library = view(false, id(1), "小星星变奏", FOUR);
            s.frame(-1, -1);
            s.clickCenter(s.ui.bottom.sign.rect);
            int[] m = center(s.ui.dropdown().rowRect(0));
            s.save("lib3_update_or_new", m[0], m[1]);
        }
        // (4) 署了名、没改过：按钮是“已署名”，停在上面看是谁署的
        {
            RenderEditor.Scene s = new RenderEditor.Scene(ScoreOps.setTitle(UiFixtures.twinkle(), "小星星变奏"), 640, 360, 3);
            s.env.host.library = view(true, id(1), "小星星变奏", FOUR);
            s.frame(-1, -1);
            int[] m = center(s.ui.bottom.sign.rect);
            s.save("lib4_signed", m[0], m[1]);
        }
        // (5) 写了东西的谱子打开曲库：不能取；点了一次 ×，等第二次
        {
            RenderEditor.Scene s = new RenderEditor.Scene(UiFixtures.twinkle(), 640, 360, 3);
            s.env.host.library = view(false, null, "", FOUR);
            s.frame(-1, -1);
            s.clickCenter(s.ui.bottom.library.rect);
            s.clickCenter(s.ui.libraryPopup().removeRect(1));
            int[] m = center(s.ui.libraryPopup().removeRect(1));
            s.save("lib5_remove_armed", m[0], m[1]);
        }
        // (6) 最小的窗口、曲库满了：20 首要滚动
        {
            List<LibraryView.Entry> twenty = new ArrayList<>();
            for (int i = 0; i < 20; i++) twenty.add(e(10 + i, i % 3 == 0 ? "一个很长很长很长很长很长的曲名 " + (i + 1) : "曲子 " + (i + 1), 1 + i % 4, 1 + i % 3));
            RenderEditor.Scene s = new RenderEditor.Scene(EditorDefaults.blankScore(), 427, 240, 3);
            s.env.host.library = view(false, null, "", twenty);
            s.frame(-1, -1);
            s.clickCenter(s.ui.bottom.library.rect);
            int[] m = center(s.ui.libraryPopup().rowRect(1));
            s.save("lib6_small_full", m[0], m[1]);
        }
        // (7) 英文界面、最小窗口：三个按钮和状态行挤不挤
        System.out.println("done");
    }
}
