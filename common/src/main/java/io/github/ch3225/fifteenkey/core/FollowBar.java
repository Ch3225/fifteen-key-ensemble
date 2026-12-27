package io.github.ch3225.fifteenkey.core;

import io.github.ch3225.fifteenkey.core.follow.FollowSession;
import io.github.ch3225.fifteenkey.core.follow.FollowTrack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 十五键界面最上面的一行控件：选谱子、选声部、实时 / 练习、播放 / 暂停、从头、定位、跟随转调，下面一条进度条。
 * 没有谱子时只显示一行说明；音乐盒的进度由音乐盒决定，所以没有播放按钮，进度条也只能看。
 */
final class FollowBar {
    static final int ROW_H = 16;
    /** 一行控件 + 进度条占的高度。 */
    static final int HEIGHT = ROW_H + 10;
    private static final int BAR_H = 4;
    private static final int GAP = 4;
    private static final int MENU_ROW = 12;
    private static final int MAX_FIELD = 150;
    /** 两个下拉框剩下的宽度不到这么多时，“定位”按钮只写音名。 */
    private static final int TIGHT = 170;

    private enum Menu { NONE, SOURCE, PART }

    private final FollowSession session;
    private int x;
    private int y;
    private int w;
    private int height;

    // 每次画的时候算好，点击时用；宽度 0 = 现在没有这个控件
    private int sourceW;
    private int partX;
    private int partW;
    private int modeX;
    private int modeW;
    private int playX;
    private int restartX;
    private int homeX;
    private int homeW;
    private int trackX;
    private int trackW;

    /** 谱子该把十五键放在哪（第一个键的音名，如 "G4"；null = 没有谱子），现在是不是已经在那里。 */
    private String homeName;
    private boolean atHome;
    private final Runnable goHome;
    /** “跟随转调”开着没有，点它时做什么。 */
    private final BooleanSupplier tracking;
    private final Runnable toggleTracking;

    private Menu menu = Menu.NONE;
    private int menuScroll;
    private boolean dragging;

    /** @param goHome 点“定位”时做什么 */
    FollowBar(FollowSession session, Runnable goHome, BooleanSupplier tracking, Runnable toggleTracking) {
        this.session = session;
        this.goHome = goHome;
        this.tracking = tracking;
        this.toggleTracking = toggleTracking;
    }

    /** 每帧画之前调用。 */
    void setHome(String name, boolean reached) {
        homeName = name;
        atHome = reached;
    }

    /** @param screenHeight 菜单最长能展开到哪 */
    void layout(int x, int y, int w, int screenHeight) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.height = screenHeight;
    }

    private int barY() {
        return y + ROW_H + 4;
    }

    // =========================================================== 文字

    private String sourceText(UiCanvas c, FollowSession.Source s) {
        String key = switch (s.kind()) {
            case BOX -> "fifteen_key_ensemble.follow.source_box";
            case HAND -> "fifteen_key_ensemble.follow.source_hand";
            case SHEET -> "fifteen_key_ensemble.follow.source_sheet";
        };
        return c.translate(key).replace("{0}", s.title());
    }

    private String partText(UiCanvas c, int part) {
        if (part < 0) {
            return c.translate("fifteen_key_ensemble.follow.part_none");
        }
        return partName(c, session.track(), part);
    }

    static String partName(UiCanvas c, FollowTrack track, int part) {
        String name = track.partName(part);
        return (part + 1) + ". " + (name.isEmpty() ? c.translate("fifteen_key_ensemble.follow.part_unnamed") : name);
    }

    // =========================================================== 画

    void render(KeyboardCanvas c, Mesh m, int mx, int my) {
        FollowSession.Source src = session.source();
        partW = modeW = homeW = trackW = 0;
        playX = restartX = -1;
        if (src == null) {
            sourceW = 0;
            c.text(FifteenKeyboard.fit(c, c.translate("fifteen_key_ensemble.follow.none"), w), x, y + 4, KeyboardTheme.COLOR_HINT);
            return;
        }
        boolean own = session.ownClock();
        String mode = c.translate(session.practice() ? "fifteen_key_ensemble.follow.practice" : "fifteen_key_ensemble.follow.live");
        int fixed = 0;
        if (own) {
            modeW = c.textWidth(mode) + 10;
            fixed = modeW + GAP + (ROW_H + GAP) * 2;
        }
        String home = homeName == null ? "" : c.translate("fifteen_key_ensemble.follow.home").replace("{0}", homeName);
        String on = c.translate("fifteen_key_ensemble.follow.track_key.on");
        String off = c.translate("fifteen_key_ensemble.follow.track_key.off");
        if (homeName != null) {
            // 开、关两种文字取宽的，切换时别的控件不动；地方不够就只画图标
            trackW = Math.max(c.textWidth(on), c.textWidth(off)) + 10;
            if (w - fixed - c.textWidth(home) - 10 - GAP - trackW - GAP < TIGHT) {
                trackW = ROW_H;
            }
            fixed += trackW + GAP;
            if (w - fixed - c.textWidth(home) - 10 - GAP < TIGHT) {
                home = "1 = " + homeName;
            }
            homeW = c.textWidth(home) + 10;
            fixed += homeW + GAP;
        }
        // 谱子和声部两个下拉框分剩下的宽度
        int room = w - fixed;
        FollowTrack track = session.track();
        String part = track == null ? "" : partText(c, session.part());
        int each = Math.min(MAX_FIELD, track == null ? room : (room - GAP) / 2);
        String title = sourceText(c, src);
        sourceW = Math.min(each, c.textWidth(title) + 18);
        field(c, m, x, sourceW, title, menu == Menu.SOURCE, mx, my);
        int at = x + sourceW + GAP;
        if (track == null) {
            c.text(c.translate(src.failed() ? "fifteen_key_ensemble.follow.failed" : "fifteen_key_ensemble.follow.loading"), at, y + 4, KeyboardTheme.COLOR_HINT);
            return;
        }
        partX = at;
        partW = Math.min(each, c.textWidth(part) + 18);
        field(c, m, partX, partW, part, menu == Menu.PART, mx, my);
        at += partW + GAP;
        if (own) {
            modeX = at;
            FifteenKeyboard.drawWidget(c, modeX, y, modeW, ROW_H, mode, mx, my);
            at += modeW + GAP;
            playX = at;
            icon(c, m, playX, session.isRunning() ? 1 : 0, mx, my);
            restartX = at + ROW_H + GAP;
            icon(c, m, restartX, 2, mx, my);
            at = restartX + ROW_H + GAP;
        }
        if (homeW > 0) {
            homeX = at;
            FifteenKeyboard.drawWidget(c, homeX, y, homeW, ROW_H, "", mx, my);
            c.text(home, homeX + 5, y + 4, atHome ? KeyboardTheme.COLOR_HINT : KeyboardTheme.COLOR_SCORE_KEY);
            trackX = homeX + homeW + GAP;
            boolean follows = tracking.getAsBoolean();
            FifteenKeyboard.drawSwitch(c, trackX, y, trackW, ROW_H, trackW == ROW_H ? "" : follows ? on : off, follows, mx, my);
            if (trackW == ROW_H) { // 箭头指向一颗珠子（表盘上谱子的调也是一颗珠子）
                int color = follows ? KeyboardTheme.COLOR_PIANO_SPAN : KeyboardTheme.COLOR_HINT;
                double b = y + ROW_H / 2.0;
                m.rect(trackX + 3, b - 0.75, trackX + 6, b + 0.75, color, color);
                m.tri(trackX + 6, b - 3, color, trackX + 6, b + 3, color, trackX + 9, b, color);
                m.roundRect(trackX + 11.5, b, 2, 2, FifteenKeyboard.BEAD, color);
                m.flush(c, false);
            }
        }
        progress(c, m, own, mx, my);
    }

    private void field(KeyboardCanvas c, Mesh m, int fx, int fw, String text, boolean open, int mx, int my) {
        FifteenKeyboard.drawWidget(c, fx, y, fw, ROW_H, "", open ? fx : mx, open ? y : my);
        c.text(FifteenKeyboard.fit(c, text, fw - 16), fx + 4, y + 4, KeyboardTheme.WIDGET_TEXT);
        double ax = fx + fw - 7;
        double ay = y + ROW_H / 2.0;
        m.tri(ax - 3, ay - 1.5, 0xFFFFFFFF, ax + 3, ay - 1.5, 0xFFFFFFFF, ax, ay + 2, 0xFFFFFFFF);
        m.flush(c, false);
    }

    /** 0 播放，1 暂停，2 从头。 */
    private void icon(KeyboardCanvas c, Mesh m, int ix, int kind, int mx, int my) {
        FifteenKeyboard.drawWidget(c, ix, y, ROW_H, ROW_H, "", mx, my);
        double a = ix + ROW_H / 2.0;
        double b = y + ROW_H / 2.0;
        int white = 0xFFFFFFFF;
        switch (kind) {
            case 0 -> m.tri(a - 2.5, b - 4, white, a - 2.5, b + 4, white, a + 4, b, white);
            case 1 -> {
                m.rect(a - 3.5, b - 4, a - 1, b + 4, white, white);
                m.rect(a + 1, b - 4, a + 3.5, b + 4, white, white);
            }
            default -> {
                m.rect(a - 4, b - 4, a - 2.5, b + 4, white, white);
                m.tri(a + 4, b - 4, white, a + 4, b + 4, white, a - 2, b, white);
            }
        }
        m.flush(c, false);
    }

    private void progress(KeyboardCanvas c, Mesh m, boolean own, int mx, int my) {
        int by = barY();
        double len = session.length();
        double f = len <= 0 ? 0 : Math.max(0, Math.min(1, session.position() / len));
        boolean hover = own && (dragging || overBar(mx, my));
        String time = time(session.position()) + " / " + time(len);
        int barW = w - c.textWidth(time) - 6;
        m.rect(x, by, x + barW, by + BAR_H, 0x99101820, 0x99101820);
        m.rect(x, by, x + barW * f, by + BAR_H, KeyboardTheme.COLOR_PIANO_SPAN, KeyboardTheme.COLOR_PIANO_SPAN);
        double k = hover ? 2 : 1;
        m.rect(x + barW * f - 1, by - k, x + barW * f + 1, by + BAR_H + k, 0xFFFFFFFF, 0xFFFFFFFF);
        m.flush(c, false);
        c.text(time, x + barW + 6, by - 2, KeyboardTheme.COLOR_HINT);
        shownBarW = barW;
    }

    private int shownBarW;

    /** 0 以前（空小节）显示成 -0:02 这样。 */
    private static String time(double seconds) {
        int s = (int) (seconds < 0 ? Math.ceil(-seconds) : Math.floor(seconds));
        return (seconds < 0 && s > 0 ? "-" : "") + s / 60 + (s % 60 < 10 ? ":0" : ":") + s % 60;
    }

    // =========================================================== 菜单

    private int menuX() {
        return menu == Menu.SOURCE ? x : partX;
    }

    private int menuW(UiCanvas c) {
        int need = 0;
        for (String s : menuItems(c)) {
            need = Math.max(need, c.textWidth(s));
        }
        return Math.min(x + w - menuX(), Math.max(menu == Menu.SOURCE ? sourceW : partW, need + 10));
    }

    private int menuCount() {
        return menu == Menu.SOURCE ? session.sources().size() : session.track() == null ? 0 : session.track().partCount() + 1;
    }

    private int menuVisible() {
        return Math.min(menuCount(), Math.max(3, (height - y - ROW_H - 12) / MENU_ROW));
    }

    private List<String> menuItems(UiCanvas c) {
        List<String> out = new ArrayList<>();
        if (menu == Menu.SOURCE) {
            for (FollowSession.Source s : session.sources()) {
                String text = sourceText(c, s);
                out.add(session.usable(s) ? text : c.translate("fifteen_key_ensemble.follow.blocked").replace("{0}", text));
            }
        } else if (session.track() != null) {
            for (int p = -1; p < session.track().partCount(); p++) {
                out.add(partText(c, p));
            }
        }
        return out;
    }

    private int shownMenuW;

    /** 展开的菜单要盖住别的东西，所以最后画。 */
    void renderMenu(KeyboardCanvas c, int mx, int my) {
        if (menu == Menu.NONE) {
            return;
        }
        List<String> items = menuItems(c);
        if (items.isEmpty()) {
            menu = Menu.NONE;
            return;
        }
        int visible = menuVisible();
        menuScroll = Math.max(0, Math.min(menuScroll, items.size() - visible));
        int mw = shownMenuW = menuW(c);
        int left = menuX();
        int top = y + ROW_H + 1;
        c.fill(left, top, left + mw, top + visible * MENU_ROW + 2, KeyboardTheme.WIDGET_BORDER);
        c.fill(left + 1, top + 1, left + mw - 1, top + visible * MENU_ROW + 1, 0xF0141A22);
        int current = menu == Menu.PART ? session.part() + 1 : session.sources().indexOf(session.source());
        for (int i = 0; i < visible; i++) {
            int item = i + menuScroll;
            int ry = top + 1 + i * MENU_ROW;
            boolean usable = menu == Menu.PART || session.usable(session.sources().get(item));
            if (usable && mx >= left && mx < left + mw && my >= ry && my < ry + MENU_ROW) {
                c.fill(left + 1, ry, left + mw - 1, ry + MENU_ROW, 0x44FFFFFF);
            }
            c.text(FifteenKeyboard.fit(c, items.get(item), mw - 10), left + 5, ry + 2,
                    !usable ? KeyboardTheme.COLOR_DISABLED : item == current ? KeyboardTheme.COLOR_PIANO_SPAN : KeyboardTheme.WIDGET_TEXT);
        }
        if (visible < items.size()) { // 右边的滚动条
            int h = visible * MENU_ROW;
            int barH = Math.max(6, h * visible / items.size());
            int off = (h - barH) * menuScroll / (items.size() - visible);
            c.fill(left + mw - 3, top + 1 + off, left + mw - 1, top + 1 + off + barH, 0xAAFFFFFF);
        }
    }

    // =========================================================== 输入

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private boolean overBar(double mx, double my) {
        return inside(mx, my, x - 2, barY() - 3, shownBarW + 4, BAR_H + 6);
    }

    /** 菜单开着时，点哪里都由它处理。 */
    boolean click(double mx, double my) {
        if (menu != Menu.NONE) {
            Menu was = menu;
            int left = menuX();
            int row = (int) Math.floor((my - (y + ROW_H + 2)) / MENU_ROW);
            menu = Menu.NONE;
            if (mx >= left && mx < left + shownMenuW && row >= 0 && row < visibleOf(was)) {
                int item = row + menuScroll;
                if (was == Menu.SOURCE && item < session.sources().size()) {
                    session.choose(session.sources().get(item));
                } else if (was == Menu.PART) {
                    session.choosePart(item - 1);
                }
            }
            return true;
        }
        if (sourceW > 0 && inside(mx, my, x, y, sourceW, ROW_H)) {
            open(Menu.SOURCE);
            return true;
        }
        if (partW > 0 && inside(mx, my, partX, y, partW, ROW_H)) {
            open(Menu.PART);
            return true;
        }
        if (modeW > 0 && inside(mx, my, modeX, y, modeW, ROW_H)) {
            session.setPractice(!session.practice());
            return true;
        }
        if (playX >= 0 && inside(mx, my, playX, y, ROW_H, ROW_H)) {
            session.togglePlay();
            return true;
        }
        if (restartX >= 0 && inside(mx, my, restartX, y, ROW_H, ROW_H)) {
            session.restart();
            return true;
        }
        if (homeW > 0 && inside(mx, my, homeX, y, homeW, ROW_H)) {
            goHome.run();
            return true;
        }
        if (trackW > 0 && inside(mx, my, trackX, y, trackW, ROW_H)) {
            toggleTracking.run();
            return true;
        }
        if (session.ownClock() && overBar(mx, my)) {
            dragging = true;
            drag(mx);
            return true;
        }
        return false;
    }

    private int visibleOf(Menu m) {
        Menu keep = menu;
        menu = m;
        int v = menuVisible();
        menu = keep;
        return v;
    }

    private void open(Menu m) {
        menu = m;
        int current = m == Menu.PART ? session.part() + 1 : session.sources().indexOf(session.source());
        menuScroll = Math.max(0, current - menuVisible() / 2);
    }

    boolean isDragging() {
        return dragging;
    }

    void drag(double mx) {
        session.seek((mx - x) / Math.max(1, shownBarW));
    }

    void release() {
        dragging = false;
    }

    boolean scroll(double delta) {
        if (menu == Menu.NONE) {
            return false;
        }
        menuScroll -= (int) Math.signum(delta);
        return true;
    }

    /** 鼠标停着的控件的说明（翻译键），没有 = null。 */
    String tooltipKey(double mx, double my) {
        if (menu != Menu.NONE) {
            return null;
        }
        if (modeW > 0 && inside(mx, my, modeX, y, modeW, ROW_H)) {
            return session.practice() ? "fifteen_key_ensemble.follow.practice.tooltip" : "fifteen_key_ensemble.follow.live.tooltip";
        }
        if (partW > 0 && inside(mx, my, partX, y, partW, ROW_H)) {
            return "fifteen_key_ensemble.follow.part.tooltip";
        }
        if (playX >= 0 && inside(mx, my, playX, y, ROW_H, ROW_H)) {
            return session.isRunning() ? "fifteen_key_ensemble.follow.pause" : "fifteen_key_ensemble.follow.play";
        }
        if (restartX >= 0 && inside(mx, my, restartX, y, ROW_H, ROW_H)) {
            return "fifteen_key_ensemble.follow.restart";
        }
        if (homeW > 0 && inside(mx, my, homeX, y, homeW, ROW_H)) {
            return "fifteen_key_ensemble.follow.home.tooltip";
        }
        if (trackW > 0 && inside(mx, my, trackX, y, trackW, ROW_H)) {
            return "fifteen_key_ensemble.follow.track_key.tooltip";
        }
        return null;
    }
}
