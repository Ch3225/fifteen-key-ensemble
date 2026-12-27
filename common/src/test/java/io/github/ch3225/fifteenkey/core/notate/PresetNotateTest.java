package io.github.ch3225.fifteenkey.core.notate;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;

import org.junit.jupiter.api.Test;

/** 预置乐谱能被记谱层正确排成小节：每个声部、每个小节铺满，没有破碎的小节。 */
class PresetNotateTest {
    @Test
    void presetsNotateWithoutBrokenBars() {
        int[] expectedMeasures = {25, 34}; // 结尾各留了一个空小节（决策 #39）
        int k = 0;
        for (String id : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(id);
            for (int p = 0; p < s.parts().size(); p++) {
                NotatedPart np = Notator.notate(s, p, 0);
                NotateTesting.assertTiles(s, np);
                assertEquals(expectedMeasures[k], np.measures().size(), id + " part " + p);
            }
            k++;
        }
    }

    @Test
    void pickupBarIsOneBeat() {
        Score s = PresetScores.get("auld_lang_syne");
        NotatedPart np = Notator.notate(s, 0, 0);
        NotatedMeasure pick = np.measures().get(0);
        assertEquals(Score.PPQ, pick.lengthTicks());
        assertTrue(pick.pickup());
        assertEquals(0, pick.number());
        // 弱起小节用第一个拍号 4/4（没有假的 1/4），并印拍号；其后第一个整小节是第 1 小节、不再印拍号
        assertEquals(4, pick.num());
        assertEquals(4, pick.den());
        assertTrue(pick.showTimeSig());
        NotatedMeasure first = np.measures().get(1);
        assertEquals(4 * Score.PPQ, first.lengthTicks());
        assertEquals(Score.PPQ, first.startTick());
        assertEquals(1, first.number());
        assertFalse(first.showTimeSig());
    }
}
