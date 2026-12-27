package io.github.ch3225.fifteenkey.musicbox.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 弹出的可搜索列表：上面搜索框（一直有输入焦点），下面可滚动的行。事件由界面转交，开关也由界面管。
 * 整个画在 z = {@link #Z}：物品图标和手里拿着的物品会画到三四百的深度，普通的 fill 盖不住它们。
 */
final class PickList {
    /** 一行：图标（可为空）、名字、第二行小字（可为空串）、只参与搜索的 id、是不是当前项、选中时做什么。 */
    record Row(ItemStack icon, String name, String detail, String id, boolean current, Runnable pick) {
        private boolean matches(String query) {
            return contains(name, query) || contains(detail, query) || contains(id, query);
        }

        private static boolean contains(String text, String query) {
            return text.toLowerCase(Locale.ROOT).contains(query);
        }
    }

    private static final int Z = 500;
    private static final int PAD = 3;
    private static final int SEARCH_H = 14;
    private static final int SCROLL_W = 4;

    private final Font font;
    private final List<Row> all;
    private final List<Row> shown = new ArrayList<>();
    private final EditBox search;
    private final int x, y, w, h, rowH, visible, listY;
    /** 最上面显示的是第几行。 */
    private int top;

    /**
     * twoLines：每行有第二行小字（更宽、更高）。(anchorX, anchorY) 是想放的左上角，放不下时往左、往上挪到屏幕里；
     * 两种尺寸都在最小的 GUI（320×240）内。
     */
    PickList(Font font, List<Row> rows, boolean twoLines, int anchorX, int anchorY, int screenW, int screenH) {
        this.font = font;
        this.all = rows;
        this.w = twoLines ? 200 : 150;
        this.rowH = twoLines ? 20 : 18;
        this.visible = twoLines ? 8 : 9;
        this.h = PAD + SEARCH_H + PAD + visible * rowH + PAD;
        this.x = Math.max(PAD, Math.min(anchorX, screenW - w - PAD));
        this.y = Math.max(PAD, Math.min(anchorY, screenH - h - PAD));
        this.listY = y + PAD + SEARCH_H + PAD;
        Component hint = Component.translatable("fifteen_key_ensemble.music_box.search");
        search = new EditBox(font, x + PAD + 1, y + PAD + 1, w - 2 * PAD - 2, SEARCH_H - 2, hint);
        search.setHint(hint);
        search.setFocused(true);
        search.setResponder(this::filter);
        filter("");
        for (int i = 0; i < shown.size(); i++) {
            if (shown.get(i).current()) {
                top = clampTop(i - visible / 2);
                break;
            }
        }
    }

    private void filter(String text) {
        String query = text.toLowerCase(Locale.ROOT);
        shown.clear();
        for (Row r : all) {
            if (r.matches(query)) {
                shown.add(r);
            }
        }
        top = 0;
    }

    private int clampTop(int value) {
        return Math.max(0, Math.min(value, shown.size() - visible));
    }

    void tick() {
        search.tick();
    }

    void scroll(double delta) {
        top = clampTop(top - (int) Math.signum(delta));
    }

    /** 鼠标按下。返回 false = 列表该关了（点在外面，或选中了一行）。 */
    boolean click(double mx, double my, int button) {
        if (mx < x || mx >= x + w || my < y || my >= y + h) {
            return false;
        }
        search.mouseClicked(mx, my, button);
        search.setFocused(true);
        int row = rowAt(mx, my);
        if (button != 0 || row < 0) {
            return true;
        }
        shown.get(row).pick().run();
        return false;
    }

    /** 回车：选搜索到的第一项。还没输入，或没有匹配项时返回 false。 */
    boolean chooseFirst() {
        if (shown.isEmpty() || search.getValue().isBlank()) {
            return false;
        }
        shown.get(0).pick().run();
        return true;
    }

    void keyPressed(int key, int scanCode, int modifiers) {
        search.keyPressed(key, scanCode, modifiers);
    }

    void charTyped(char c, int modifiers) {
        search.charTyped(c, modifiers);
    }

    private int rowAt(double mx, double my) {
        if (mx < x + PAD || mx >= x + w - PAD || my < listY || my >= listY + visible * rowH) {
            return -1;
        }
        int row = top + (int) ((my - listY) / rowH);
        return row < shown.size() ? row : -1;
    }

    void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF303030);
        search.render(g, mouseX, mouseY, partialTick);
        if (shown.isEmpty()) {
            g.drawString(font, Component.translatable("fifteen_key_ensemble.music_box.no_match"), x + PAD + 2, listY + 4, 0xFFA0A0A0, false);
        }
        int hovered = rowAt(mouseX, mouseY);
        boolean scrolls = shown.size() > visible;
        int right = x + w - PAD - (scrolls ? SCROLL_W + 1 : 0);
        for (int i = top; i < Math.min(shown.size(), top + visible); i++) {
            row(g, shown.get(i), listY + (i - top) * rowH, right, i == hovered);
        }
        if (scrolls) {
            int trackH = visible * rowH;
            int barH = Math.max(8, trackH * visible / shown.size());
            int barY = listY + (trackH - barH) * top / (shown.size() - visible);
            g.fill(x + w - PAD - SCROLL_W, listY, x + w - PAD, listY + trackH, 0xFF000000);
            g.fill(x + w - PAD - SCROLL_W, barY, x + w - PAD, barY + barH, 0xFFA0A0A0);
        }
        g.pose().popPose();
    }

    private void row(GuiGraphics g, Row r, int ry, int right, boolean hovered) {
        if (r.current() || hovered) {
            g.fill(x + PAD, ry, right, ry + rowH, r.current() ? 0xFF3A6EA5 : 0xFF505050);
        }
        int tx = x + PAD + 2;
        if (!r.icon().isEmpty()) {
            g.renderFakeItem(r.icon(), tx, ry + 1);
        }
        // 只有一行的列表（乐器）都留出图标位，“空”那一项的文字才和别的对齐
        if (r.detail().isEmpty() && rowH == 18) {
            tx += 20;
        }
        int maxW = right - tx - 2;
        if (rowH == 18) {
            g.drawString(font, font.plainSubstrByWidth(r.name(), maxW), tx, ry + 5, 0xFFFFFFFF, false);
        } else {
            g.drawString(font, font.plainSubstrByWidth(r.name(), maxW), tx, ry + 2, 0xFFFFFFFF, false);
            g.drawString(font, font.plainSubstrByWidth(r.detail(), maxW), tx, ry + 11, 0xFFB0B0B0, false);
        }
    }
}
