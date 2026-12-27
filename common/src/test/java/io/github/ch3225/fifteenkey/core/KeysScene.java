package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowSession;

/** 十五个按钮的离线场景，排版公式照抄 {@link FifteenKeyboard}。 */
final class KeysScene {
    static final int COLS = 5;
    static final int ROWS = 3;
    static final int COUNT = 15;
    private static final double SPACING = 0.2;
    private static final double BUTTON_FILL = 0.935;

    private final int button;
    private final int spacing;
    private final int left;
    private final int top;
    private final double half;
    private final double corner;
    private final double[] rim;
    private final FollowSession session = new FollowSession();

    KeysScene(int guiWidth, int guiHeight, int button) {
        this.button = button;
        spacing = Math.max(3, (int) Math.round(button * SPACING));
        half = button * BUTTON_FILL / 2;
        corner = half * 0.44;
        rim = Mesh.rimAngles(half, corner);
        left = (guiWidth - (COLS * button + (COLS - 1) * spacing)) / 2;
        top = (guiHeight - (ROWS * button + (ROWS - 1) * spacing)) / 2;
    }

    private final KeyEffects.Place place = new KeyEffects.Place() {
        @Override
        public double x(int key) {
            return left + (key % COLS) * (button + spacing) + button / 2.0;
        }

        @Override
        public double y(int key) {
            return top + (key / COLS) * (button + spacing) + button / 2.0;
        }
    };

    KeyEffects.Place place() {
        return place;
    }

    double size() {
        return half * 2;
    }

    double half() {
        return half;
    }

    double corner() {
        return corner;
    }

    double[] rim() {
        return rim;
    }

    /** 只往 m 里攒三角形，不 flush。press、glow 可以是 null（全 0）。 */
    void drawKeys(Mesh m, double[] press, double[] glow, double px) {
        for (int i = 0; i < COUNT; i++) {
            FollowPainter.button(m, session, n -> -1, i, true, place.x(i), place.y(i), half, corner, rim,
                    KeyboardTheme.NOTE_ARGB[i % 7] & 0xFFFFFF, 0,
                    press == null ? 0 : press[i], glow == null ? 0 : glow[i], px);
        }
    }

    static void background(OfflineCanvas c) {
        int h = c.image().getHeight();
        int w = c.image().getWidth();
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            int rgb = 0xFF000000 | KeyboardTheme.mix(0x1B2130, 0x0E1118, y / (h - 1.0));
            java.util.Arrays.fill(row, rgb);
            c.image().setRGB(0, y, w, 1, row, 0, w);
        }
    }
}
