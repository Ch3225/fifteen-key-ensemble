package io.github.ch3225.fifteenkey.core.score;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.sheet.TimeSignature;
import java.util.List;
import org.junit.jupiter.api.Test;

class TimeKeySigMapTest {
    @Test
    void measureTicksAcrossChanges() {
        TimeSigMap m = new TimeSigMap(List.of(
                new TimeSigMap.Change(4, 6, 8), new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(2, 3, 4)));
        int[] starts = {0, 1920, 3840, 5280, 6720, 8160};
        for (int i = 0; i < starts.length; i++) assertEquals(starts[i], m.measureStartTick(i), "measure " + i);
        assertEquals(0, m.measureAt(0));
        assertEquals(0, m.measureAt(1919));
        assertEquals(1, m.measureAt(1920));
        assertEquals(2, m.measureAt(3840));
        assertEquals(2, m.measureAt(5279));
        assertEquals(3, m.measureAt(5280));
        assertEquals(4, m.measureAt(6720));
        assertEquals(4, m.measureAt(8159));
        assertEquals(5, m.measureAt(8160));
        assertEquals(68, m.measureAt(100000));
        assertEquals(new TimeSigMap.Change(2, 3, 4), m.changeAtTick(5000));
        assertEquals(new TimeSigMap.Change(4, 6, 8), m.changeAtMeasure(10));
        assertEquals(1440, m.changeAtMeasure(4).measureTicks());
        assertEquals(new TimeSigMap.Change(0, 4, 4), m.changes().get(0));
    }

    @Test
    void emptyIsCommonTimeAndSheetSignaturesConvert() {
        assertEquals(List.of(new TimeSigMap.Change(0, 4, 4)), TimeSigMap.COMMON.changes());
        assertEquals(TimeSigMap.COMMON, new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4))));
        assertEquals(7680, TimeSigMap.COMMON.measureStartTick(4));
        assertEquals(new TimeSigMap.Change(0, 6, 8), TimeSigMap.of(TimeSignature.SIX_EIGHT).changes().get(0));
        assertEquals(new TimeSigMap.Change(0, 3, 4), TimeSigMap.of(TimeSignature.THREE_FOUR).changes().get(0));
        assertEquals(30, new TimeSigMap.Change(0, 1, 64).measureTicks());
    }

    @Test
    void invalidTimeSignaturesRejected() {
        assertThrows(IllegalArgumentException.class, () -> new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 3))));
        assertThrows(IllegalArgumentException.class, () -> new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 128))));
        assertThrows(IllegalArgumentException.class, () -> new TimeSigMap(List.of(new TimeSigMap.Change(0, 0, 4))));
        assertThrows(IllegalArgumentException.class, () -> new TimeSigMap(List.of(new TimeSigMap.Change(1, 4, 4))));
        assertThrows(IllegalArgumentException.class, () -> new TimeSigMap(List.of(
                new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(0, 3, 4))));
    }

    @Test
    void keySignatureLookup() {
        KeySigMap k = new KeySigMap(List.of(
                new KeySigMap.Change(3840, -3), new KeySigMap.Change(0, 0), new KeySigMap.Change(1920, 2)));
        assertEquals(0, k.fifthsAt(-5));
        assertEquals(0, k.fifthsAt(0));
        assertEquals(0, k.fifthsAt(1919));
        assertEquals(2, k.fifthsAt(1920));
        assertEquals(-3, k.fifthsAt(5000));
        assertEquals(2, k.keyAt(2000).fifths());
        assertEquals(1920, k.changes().get(1).tick());
        assertEquals(0, KeySigMap.C_MAJOR.fifthsAt(999));
    }

    @Test
    void invalidKeySignaturesRejected() {
        assertThrows(IllegalArgumentException.class, () -> new KeySigMap(List.of(new KeySigMap.Change(0, 8))));
        assertThrows(IllegalArgumentException.class, () -> new KeySigMap(List.of(new KeySigMap.Change(-1, 0))));
        assertThrows(IllegalArgumentException.class, () -> new KeySigMap(List.of(
                new KeySigMap.Change(0, 1), new KeySigMap.Change(0, 2))));
    }
}
