package io.github.ch3225.fifteenkey.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 弹中时冒的火花的颜色：刚冒出来微微发金黄，落下去的过程中越来越金，快消失时是金色（决策 #63）。 */
class KeyEffectsSparkColorTest {
    private static int r(int c) {
        return c >> 16 & 255;
    }

    private static int g(int c) {
        return c >> 8 & 255;
    }

    private static int b(int c) {
        return c & 255;
    }

    /** 离金色有多远（各分量差的和）。 */
    private static int distance(int c) {
        return Math.abs(r(c) - r(KeyEffects.GOLD)) + Math.abs(g(c) - g(KeyEffects.GOLD)) + Math.abs(b(c) - b(KeyEffects.GOLD));
    }

    @Test
    void startsSlightlyGoldenAndEndsGold() {
        for (int base : new int[] {0xFFFFFF, 0xFF6B6B, 0x66D9E8, 0x748FFC, 0xB197FC}) {
            int born = KeyEffects.sparkColor(base, 0);
            int end = KeyEffects.sparkColor(base, 1);
            assertEquals(KeyEffects.GOLD & 0xFFFFFF, end, "快消失时是金色");
            assertTrue(distance(born) < distance(base), "刚冒出来已经带一点金黄");
            assertTrue(distance(born) > distance(base) / 2, "但只是微微发黄，还看得出原来的颜色");
        }
    }

    @Test
    void getsMoreGoldenAllTheWay() {
        int base = 0x66D9E8;
        int previous = distance(KeyEffects.sparkColor(base, 0));
        for (int i = 1; i <= 20; i++) {
            int d = distance(KeyEffects.sparkColor(base, i / 20.0));
            assertTrue(d <= previous, "越来越接近金色");
            previous = d;
        }
        assertEquals(0, previous);
        assertEquals(0, distance(KeyEffects.sparkColor(base, 0.8)), "消失之前已经全是金色");
    }

    @Test
    void theColourCarriesNoAlpha() {
        assertEquals(0, KeyEffects.sparkColor(0xFFFFFFFF, 0.3) >>> 24);
        assertEquals(KeyEffects.sparkColor(0xFFFFFF, 0.3), KeyEffects.sparkColor(0xFFFFFFFF, 0.3));
        assertEquals(KeyEffects.sparkColor(0x123456, 0), KeyEffects.sparkColor(0x123456, -1), "寿命比例夹在 0..1");
        assertEquals(KeyEffects.sparkColor(0x123456, 1), KeyEffects.sparkColor(0x123456, 5));
    }
}
