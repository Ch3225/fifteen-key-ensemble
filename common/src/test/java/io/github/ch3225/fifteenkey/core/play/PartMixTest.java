package io.github.ch3225.fifteenkey.core.play;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 各声部混音设置：默认值、截断、关着的声部系数为 0、与默认值相等的比较。 */
class PartMixTest {
    @Test
    void defaultIsFullVolumeAndOn() {
        PartMix m = PartMix.DEFAULT;
        assertEquals(100, m.volumePercent(0));
        assertTrue(m.enabled(17));
        assertEquals(1f, m.gain(5), 1e-6);
        assertEquals(1f, m.gain(1000), 1e-6);
    }

    @Test
    void gainFollowsVolumeAndSwitch() {
        PartMix m = new PartMix(new int[]{100, 50, 0, 80}, new boolean[]{true, true, true, false});
        assertEquals(1f, m.gain(0), 1e-6);
        assertEquals(0.5f, m.gain(1), 1e-6);
        assertEquals(0f, m.gain(2), 1e-6);
        assertEquals(0f, m.gain(3), 1e-6, "off = silent whatever the volume is");
        assertEquals(1f, m.gain(4), 1e-6, "beyond the arrays = default");
        assertFalse(m.enabled(3));
    }

    @Test
    void volumesAreClampedAndArraysCopied() {
        int[] v = {150, -5};
        PartMix m = new PartMix(v, new boolean[0]);
        v[0] = 1;
        assertEquals(100, m.volumePercent(0));
        assertEquals(0, m.volumePercent(1));
        assertEquals(2, m.size());
        int[] out = m.volumes();
        out[0] = 7;
        assertEquals(100, m.volumePercent(0), "volumes() returns a copy");
    }

    @Test
    void equalsComparesPartByPartWithDefaultsFilledIn() {
        PartMix allDefault = new PartMix(new int[]{100, 100, 100}, new boolean[]{true, true, true});
        assertEquals(PartMix.DEFAULT, allDefault);
        assertEquals(PartMix.DEFAULT.hashCode(), allDefault.hashCode());
        PartMix changed = new PartMix(new int[]{100, 40}, new boolean[]{true, true});
        assertNotEquals(PartMix.DEFAULT, changed);
        assertNotEquals(changed, new PartMix(new int[]{100, 40}, new boolean[]{true, false}));
        assertEquals(changed, new PartMix(new int[]{100, 40, 100}, new boolean[]{true, true, true}));
    }
}
