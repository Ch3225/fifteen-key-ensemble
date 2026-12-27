package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.PresetScores;

import java.nio.file.Path;

/**
 * 离线截图：谱表按钮“高音 / 低音 / 两行”，和两行谱表按角色分行（决策 #51、#52）。按层分行的前后对比见 {@link RenderLayers}。
 * 用法：java [-Dfifteen_key_ensemble.langDir=…] RenderStaffSwitch [输出目录]
 */
public final class RenderStaffSwitch {
    private RenderStaffSwitch() {
    }

    static int[] center(UiRect r) {
        return new int[]{r.x() + r.w() / 2, r.y() + r.h() / 2};
    }

    static RenderEditor.Scene open(String preset, int part) throws Exception {
        RenderEditor.Scene s = new RenderEditor.Scene(PresetScores.get(preset), 854, 480, 2);
        s.frame(-1, -1);
        if (part > 0) {
            s.clickCenter(s.ui.side.partRow(part));
            s.frame(-1, -1);
        }
        return s;
    }

    public static void main(String[] args) throws Exception {
        RenderEditor.setOut(Path.of(args.length > 0 ? args[0] : "D:\\tmp\\U"));
        // (1) 友谊地久天长的旋律：音都在中央 C 以上，“低音”是灰的，鼠标停上去说明原因；“高音”“两行”能点
        {
            RenderEditor.Scene s = open("auld_lang_syne", 0);
            int[] m = center(s.ui.side.staffBass.rect);
            s.clickCenter(s.ui.side.staffBass.rect); // 点了没反应
            s.save("staff1_bass_greyed", m[0], m[1]);
            // (2) 点“两行”：旋律原来写在高音谱表上，整条留在上面一行
            s.clickCenter(s.ui.side.staffGrand.rect);
            s.frame(-1, -1);
            s.save("staff2_melody_both", -1, -1);
        }
        // (3) 同一首的钢琴声部：预置曲里就是两行，哪个音在哪一行按角色写（每组分解和弦的低音在下面）
        open("auld_lang_syne", 2).save("staff3_piano_by_role", -1, -1);
        // (4) 天鹅湖的竖琴：两行，每组的根音和五度在下面
        open("swan_lake", 2).save("staff4_harp_by_role", -1, -1);
        // (4b) 铃儿响叮当的吉他伴奏：“低音 + 和弦”，低音在下面一行，和弦在上面一行
        open("jingle_bells", 3).save("staff4b_guitar_by_role", -1, -1);
        // (5) 致爱丽丝的小提琴长音（音多数在中央 C 以下，但小提琴只用高音谱号）：存的是高音谱表，“高音”不会变灰
        {
            RenderEditor.Scene s = open("fur_elise", 2);
            s.save("staff5_violin_treble", -1, -1);
            // (6) 点“两行”：这个声部是一层（一条长音线），整条留在原来那一行（上面），下面一行空着（决策 #52）
            s.clickCenter(s.ui.side.staffGrand.rect);
            s.frame(-1, -1);
            s.save("staff6_violin_both", -1, -1);
            // (7) 改成低音谱表也可以（这个声部低音多），再点“高音”还能回来
            s.clickCenter(s.ui.side.staffBass.rect);
            s.frame(-1, -1);
            s.save("staff7_violin_bass", -1, -1);
            s.clickCenter(s.ui.side.staffTreble.rect);
            s.frame(-1, -1);
            s.save("staff8_violin_treble_again", -1, -1);
        }
        // (9) 土耳其进行曲的左手（存的是低音谱表，偶尔高过中央 C）：点“两行”，一只手是一层，整条留在下面一行（决策 #52）
        {
            RenderEditor.Scene s = open("turkish_march", 1);
            s.clickCenter(s.ui.side.staffGrand.rect);
            s.frame(-1, -1);
            s.save("staff9_left_hand_both", -1, -1);
        }
    }
}
