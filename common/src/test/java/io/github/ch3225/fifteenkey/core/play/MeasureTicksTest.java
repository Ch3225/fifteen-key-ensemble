package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import org.junit.jupiter.api.Test;

class MeasureTicksTest {
    @Test
    void everyMeasureStartMapsBackToItself() {
        for (String id : new String[]{"twinkle", "auld_lang_syne"}) {
            Score s = PresetScores.get(id);
            MeasureTicks m = new MeasureTicks(s);
            assertTrue(m.count() > 8, id);
            assertEquals(0, m.start(0));
            for (int i = 0; i < m.count(); i++) {
                assertEquals(i, m.at(m.start(i)), id);
                // 跳过去的位置不晚于小节的第一个音，也不早过一个 tick
                double exact = s.tempo().secondsAt(s.timeSigs().measureStartTick(i)) * 20;
                assertTrue(m.start(i) <= exact + 1e-6 && m.start(i) > exact - 1, id);
            }
            assertEquals(0, m.at(-40), "空小节算第一小节");
            assertEquals(m.count() - 1, m.at(1_000_000));
        }
        assertTrue(new MeasureTicks(PresetScores.get("auld_lang_syne")).hasPickup());
    }
}
