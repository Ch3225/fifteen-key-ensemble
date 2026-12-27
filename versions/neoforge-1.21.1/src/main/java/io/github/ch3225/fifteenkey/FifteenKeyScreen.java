package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.FifteenKeyboard;
import io.github.ch3225.fifteenkey.core.XercaBridge;
import io.github.ch3225.fifteenkey.follow.client.FollowSources;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class FifteenKeyScreen extends Screen {
    private final XercaBridge bridge;
    private final Screen original;
    private final FifteenKeyboard keyboard;
    private final FollowSources sources;

    public FifteenKeyScreen(XercaBridge bridge, Screen original) {
        super(original.getTitle());
        this.bridge = bridge;
        this.original = original;
        this.keyboard = new FifteenKeyboard(bridge, bridge.minOctave(), bridge.maxOctave());
        this.keyboard.setSheetSource(SheetFinder::find, original.getClass().getClassLoader());
        this.sources = new FollowSources(bridge.instrument());
        this.keyboard.setFollowHost(sources);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        keyboard.layout(width, height);
        sources.open();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Canvas canvas = new Canvas(g, font);
        keyboard.render(canvas, mouseX, mouseY);
        super.render(g, mouseX, mouseY, partialTick);
        String tip = keyboard.hoverTooltip(canvas, mouseX, mouseY);
        if (tip != null) {
            g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
        }
    }

    /** 不画背景：1.21 的 super.render 会先画模糊和压暗，会盖住已经画好的键盘（1.20.1 这个界面本来就没有背景）。 */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            FifteenKeyboard.Action action = keyboard.mouseClicked(x, y);
            if (action == FifteenKeyboard.Action.SWITCH_TO_NORMAL) {
                switchToNormal();
                return true;
            }
            if (action == FifteenKeyboard.Action.HANDLED) {
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == 0) {
            keyboard.mouseReleased();
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0) {
            keyboard.mouseDragged(x, y);
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (keyboard.mouseScrolled(x, y, scrollY)) {
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (keyboard.keyPressed(key, modifiers)) {
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        if (keyboard.keyReleased(key)) {
            return true;
        }
        return super.keyReleased(key, scanCode, modifiers);
    }

    @Override
    public void tick() {
        // 原界面的 tick 会在乐器方块被拆掉时关闭界面
        original.tick();
    }

    @Override
    public void removed() {
        keyboard.close();
        sources.close();
        original.removed();
    }

    private void switchToNormal() {
        XercaBridge.fifteenKeyMode = false;
        Object normal = bridge.newNormalScreen(original.getTitle());
        minecraft.setScreen(normal instanceof Screen s ? s : null);
    }
}
