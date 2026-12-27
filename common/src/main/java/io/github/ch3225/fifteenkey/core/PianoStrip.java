package io.github.ch3225.fifteenkey.core;

/**
 * 十五键下方的一排钢琴键：画出全部 96 个音（A0 ~ #G8，八个八度），用同色圆球标出 15 个键落在哪些琴键上，
 * 外面加一个框。同时负责"横坐标 ↔ 琴键"的换算（拖动换八度用）。音符编号与原 mod 相同：0 = A0，MIDI 音高 = 编号 + 21。
 * 有谱子、而 15 个键不在谱子建议的位置时，再用一个很淡的灰框标出那个位置（决策 #44）。
 *
 * <p>不保存音域（音域在 {@link FifteenKeyboard} 里），只保存动画：框和圆球像挂在弹簧上一样滑到新位置，
 * 滑到头时顶一下再弹回来。</p>
 */
final class PianoStrip {
    static final int KEY_COUNT = 96;
    /** 96 个音里白键的个数。 */
    static final int WHITE_COUNT = 56;
    private static final int MIDI_OFFSET = 21;
    /** 一个八度里每个半音左边（含自己）对应第几个白键：C C# D D# E F F# G G# A A# B。 */
    private static final int[] WHITE_OF = {0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6};
    /** A0 是第 1 个 MIDI 八度的第 6 个白键：把白键序号平移到从 0 开始。 */
    private static final int WHITE_SHIFT = 7 + 5;
    /** 撞到头那一下的速度和按住往外拖时最多带过去多少，单位都是白键宽度。 */
    private static final double HIT_SPEED = 45;
    private static final double MAX_LEAN = 0.5;
    /** 建议位置的灰框淡入、淡出各用多久（秒）。 */
    private static final double GHOST_FADE = 0.25;

    private int x;
    private int y;
    private int h;
    private int whiteW;
    private int blackW;
    private int blackH;

    // ---- 动画 ----
    final LimitBump bump = new LimitBump();
    private final int[] offsets;
    private final Spring left = new Spring(0);
    private final Spring right = new Spring(0);
    private final Spring ghostLeft = new Spring(0);
    private final Spring ghostRight = new Spring(0);
    /** 灰框显出来多少：0 = 看不见，1 = 完全显出来。 */
    private double ghostShown;
    private final Spring[] ballX;
    private final Spring[] ballY;
    private final Spring[] ballD;
    /** 框和圆球已经放到位（重新排版后第一帧直接就位，不滑）。 */
    private boolean placed;
    private long last;

    /** @param offsets 15 个键相对第一个键的半音数 */
    PianoStrip(int[] offsets) {
        this.offsets = offsets;
        ballX = springs(offsets.length);
        ballY = springs(offsets.length);
        ballD = springs(offsets.length);
    }

    private static Spring[] springs(int n) {
        Spring[] s = new Spring[n];
        for (int i = 0; i < n; i++) {
            s[i] = new Spring(0);
        }
        return s;
    }

    void layout(int left, int top, int height, int whiteWidth) {
        whiteW = whiteWidth;
        // 白键之间有 1 像素的缝，黑键宽度取奇数才能对称地压在缝上
        blackW = Math.max(3, (int) Math.round(whiteW * 0.6) | 1);
        x = left;
        y = top;
        h = height;
        blackH = (int) Math.round(h * 0.6);
        placed = false;
    }

    int width() {
        return WHITE_COUNT * whiteW;
    }

    int left() {
        return x;
    }

    /** 最高音 #G8 是黑键，会比最后一个白键多出半个键宽。 */
    int right() {
        return keyRight(KEY_COUNT - 1);
    }

    int octaveWidth() {
        return 7 * whiteW;
    }

    boolean contains(double mx, double my) {
        return mx >= x && mx < x + width() && my >= y - 4 && my < y + h + 4;
    }

    private static boolean black(int note) {
        return switch (Math.floorMod(note + MIDI_OFFSET, 12)) {
            case 1, 3, 6, 8, 10 -> true;
            default -> false;
        };
    }

    private static int whiteIndex(int note) {
        int midi = note + MIDI_OFFSET;
        return midi / 12 * 7 + WHITE_OF[midi % 12] - WHITE_SHIFT;
    }

    int keyLeft(int note) {
        int wx = x + whiteIndex(note) * whiteW;
        return black(note) ? wx + whiteW - 1 - blackW / 2 : wx;
    }

    int keyRight(int note) {
        return black(note) ? keyLeft(note) + blackW : keyLeft(note) + whiteW - 1;
    }

    private int lastKey(int first) {
        return Math.min(first + offsets[offsets.length - 1], KEY_COUNT - 1);
    }

    /** 从 first 开始的 15 个键在琴键上的中点横坐标。 */
    double spanCenter(int first) {
        return (keyLeft(first) + keyRight(lastKey(first))) / 2.0;
    }

    boolean inSpan(double mx, int first) {
        return mx >= keyLeft(first) - 2 && mx < keyRight(lastKey(first)) + 2;
    }

    // =========================================================== 动画

    private void tick(long now, int first, int ghost) {
        double dt = placed ? Spring.seconds(now, last) : 0;
        last = now;
        double l = keyLeft(first);
        double r = keyRight(lastKey(first));
        int side = bump.arrive(dt, Math.abs(left.at - l) < whiteW * 0.5);
        double lean = bump.lean() * MAX_LEAN * whiteW;
        follow(left, l + lean, dt, side);
        follow(right, r + lean, dt, side);
        for (int i = 0; i < offsets.length; i++) {
            int note = Math.min(first + offsets[i], KEY_COUNT - 1);
            int d = keyRight(note) - keyLeft(note);
            // 圆球：白键画在黑键下方露出的那一截正中，黑键画在靠下的位置
            int top = black(note) ? y + blackH - d - 1 : y + blackH + (h - blackH - d) / 2;
            follow(ballX[i], keyLeft(note) + lean, dt, side);
            follow(ballY[i], top, dt, 0);
            follow(ballD[i], d, dt, 0);
        }
        // 建议位置的灰框：和范围框重合时不显；刚显出来时直接就位，显着的时候换了位置（转调）就滑过去
        boolean show = ghost >= 0 && ghost != first;
        if (show) {
            if (ghostShown <= 0) {
                ghostLeft.snap(keyLeft(ghost));
                ghostRight.snap(keyRight(lastKey(ghost)));
            } else {
                follow(ghostLeft, keyLeft(ghost), dt, 0);
                follow(ghostRight, keyRight(lastKey(ghost)), dt, 0);
            }
        }
        ghostShown = Math.max(0, Math.min(1, ghostShown + (show ? dt : -dt) / GHOST_FADE));
        placed = true;
    }

    private void follow(Spring s, double goal, double dt, int kickSide) {
        if (!placed) {
            s.snap(goal);
            return;
        }
        if (kickSide != 0) {
            s.kick(kickSide, HIT_SPEED * whiteW);
        }
        s.tick(dt, goal);
    }

    // =========================================================== 绘制

    /**
     * @param first    15 个键的第一个音
     * @param ghost    谱子建议的第一个音（“定位”会移到的位置）；没有谱子时 −1。和 first 不一样时才画出来
     * @param pressed  哪些键正按着
     * @param lowNote  乐器最低音
     * @param highNote 乐器最高音
     * @param labels   是否在每个 C 下面写八度（C1、C2……）
     */
    void render(KeyboardCanvas c, long now, int first, int ghost, boolean[] pressed, int lowNote, int highNote,
                boolean labels) {
        tick(now, first, ghost);
        int[] slot = new int[KEY_COUNT]; // 琴键上是第几个键（1 起），0 = 不在 15 个键里
        for (int i = 0; i < offsets.length; i++) {
            if (first + offsets[i] < KEY_COUNT) {
                slot[first + offsets[i]] = i + 1;
            }
        }
        c.fill(x - 1, y - 1, right() + 1, y + h + 1, KeyboardTheme.PIANO_BED);
        for (int pass = 0; pass < 2; pass++) { // 先白键，后黑键
            for (int n = 0; n < KEY_COUNT; n++) {
                if (black(n) != (pass == 1)) {
                    continue;
                }
                boolean playable = n >= lowNote && n <= highNote;
                int color = slot[n] > 0 && playable && pressed[slot[n] - 1]
                        ? KeyboardTheme.NOTE_ARGB[(slot[n] - 1) % 7] // 按下时整个琴键亮起来
                        : KeyboardTheme.pianoKey(black(n), playable, lit(n));
                if (ghostShown > 0 && playable && !black(n) && !lit(n) && inGhost(n)) {
                    color = 0xFF000000 | KeyboardTheme.mix(color, KeyboardTheme.PIANO_GHOST_WHITE, ghostShown);
                }
                c.fill(keyLeft(n), y, keyRight(n), y + (black(n) ? blackH : h), color);
            }
        }
        if (ghostShown > 0) {
            int ghostColor = KeyboardTheme.COLOR_PIANO_GHOST;
            drawFrame(c, (float) ghostLeft.at - 1, (float) ghostRight.at + 1,
                    KeyboardTheme.withAlpha(ghostColor, (ghostColor >>> 24) / 255f * (float) ghostShown));
        }
        for (int i = 0; i < offsets.length; i++) {
            if (first + offsets[i] < lowNote || first + offsets[i] > highNote) {
                continue; // 乐器发不出这个音
            }
            float d = (float) ballD[i].at;
            c.textureRotated(KeyboardTheme.noteBall(i % 7, pressed[i]), (float) ballX[i].at, (float) ballY[i].at, d, d, 0, 1f);
        }
        drawSpan(c, (float) left.at - 1, (float) right.at + 1);
        if (labels) {
            for (int n = 3; n < KEY_COUNT; n += 12) { // 3 = C1
                String text = "C" + ((n + MIDI_OFFSET) / 12 - 1);
                c.text(text, keyLeft(n), y + h + 4, lit(n) ? KeyboardTheme.COLOR_TITLE : KeyboardTheme.COLOR_PIANO_LABEL);
            }
        }
    }

    /** 琴键中点在建议位置的灰框里。 */
    private boolean inGhost(int note) {
        double mid = (keyLeft(note) + keyRight(note)) / 2.0;
        return mid > ghostLeft.at && mid < ghostRight.at;
    }

    /** 琴键中点在（正在滑动的）框里：框滑到哪，哪里的琴键就亮。 */
    private boolean lit(int note) {
        double mid = (keyLeft(note) + keyRight(note)) / 2.0;
        return mid > left.at && mid < right.at;
    }

    /** 框住 15 个键的范围；这个框就是拖动换八度的"滑块"。撞到头时那一侧的边闪红。 */
    private void drawSpan(KeyboardCanvas c, float l, float r) {
        drawFrame(c, l, r, KeyboardTheme.COLOR_PIANO_SPAN);
        drawHit(c, bump.flash(-1), l, y - 2, y + h + 2, 1);
        drawHit(c, bump.flash(1), r, y - 2, y + h + 2, -1);
    }

    /** 从 l 到 r、比琴键上下各多出一点的方框（四条边互不重叠，半透明的颜色也不会叠深）。 */
    private void drawFrame(KeyboardCanvas c, float l, float r, int color) {
        int t = y - 2;
        int b = y + h + 2;
        c.fillSmooth(l - 1, t - 1, r + 1, t + 1, color);
        c.fillSmooth(l - 1, b - 1, r + 1, b + 1, color);
        c.fillSmooth(l - 1, t + 1, l + 1, b - 1, color);
        c.fillSmooth(r - 1, t + 1, r + 1, b - 1, color);
    }

    /** 边框 edge 处的红边和往框内（inward 方向）渐隐的光。 */
    private void drawHit(KeyboardCanvas c, float flash, float edge, int t, int b, int inward) {
        if (flash <= 0.01f) {
            return;
        }
        c.fillSmooth(edge - 1, t - 1, edge + 1, b + 1, KeyboardTheme.withAlpha(KeyboardTheme.COLOR_LIMIT, flash));
        for (int i = 0; i < whiteW; i++) {
            float from = edge + inward * (1 + i);
            float to = from + inward;
            c.fillSmooth(Math.min(from, to), t + 1, Math.max(from, to), b - 1,
                    KeyboardTheme.withAlpha(KeyboardTheme.COLOR_LIMIT, flash * 0.6f * (1 - i / (float) whiteW)));
        }
    }
}
