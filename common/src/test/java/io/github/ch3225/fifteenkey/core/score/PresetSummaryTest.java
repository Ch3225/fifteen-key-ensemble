package io.github.ch3225.fifteenkey.core.score;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 预置概要（同步给客户端、创造栏提示用）。 */
class PresetSummaryTest {
    @Test
    void summaryListsTitlePartsAndInstrumentItemIds() {
        for (String name : PresetScores.BUILTIN_IDS) {
            Score s = PresetScores.get(name);
            PresetScores.Summary sum = PresetScores.summarize("fifteen_key_ensemble:" + name, s, new PresetScores.Credit("w", "r"));
            assertEquals("fifteen_key_ensemble:" + name, sum.id());
            assertEquals(s.meta().title(), sum.title());
            assertEquals("w", sum.credit().work());
            assertEquals(s.parts().size(), sum.parts().size());
            for (int i = 0; i < sum.parts().size(); i++) {
                assertEquals(s.parts().get(i).name(), sum.parts().get(i).name());
                String ins = sum.parts().get(i).instrument();
                assertFalse(ins.isEmpty(), name + " part " + i + " has no instrument item id");
                assertTrue(ins.startsWith("xercamusic:"), ins);
                assertEquals(s.parts().get(i).defaultInstrument(), PresetScores.instrument(ins).index());
            }
        }
    }

    @Test
    void summaryIsImmutable() {
        PresetScores.Summary sum = PresetScores.summarize("a:b", PresetScores.get("twinkle"), PresetScores.Credit.NONE);
        try {
            sum.parts().add(new PresetScores.PartSummary("x", "y"));
            throw new AssertionError("parts list should be immutable");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }
}
