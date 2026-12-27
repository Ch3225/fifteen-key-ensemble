package io.github.ch3225.fifteenkey.selftest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.client.gui.CreativeTabsScreenPage;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/** 自检里看创造模式物品栏的命令（只在客户端主线程调用）。 */
final class InventoryCommands {
    private InventoryCommands() {
    }

    /** 打开创造模式物品栏（与按 E 相同的界面）。 */
    static String openCreative(Minecraft mc) {
        if (mc.player == null || mc.gameMode == null || !mc.gameMode.hasInfiniteItems()) {
            throw new IllegalStateException("not in a creative-mode world");
        }
        mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(),
                mc.options.operatorItemsTab().get()));
        return "screen=" + SelfTestRunner.screenName(mc);
    }

    /**
     * 切到某个物品组：参数是物品组注册名（如 xercamusic:xxx）或命名空间（取该命名空间的第一个物品组）。
     * 先翻到包含它的那一页（Forge 的分页，字段 pages 是 Forge 加的、不混淆），再在标签位置上点一下（与原版 checkTabClicked 的范围相同）。
     */
    static String selectTab(Minecraft mc, String which) {
        if (!(mc.screen instanceof CreativeModeInventoryScreen s)) {
            throw new IllegalStateException("creative inventory is not open");
        }
        CreativeModeTab tab = null;
        List<String> all = new ArrayList<>();
        for (CreativeModeTab t : BuiltInRegistries.CREATIVE_MODE_TAB) {
            ResourceLocation key = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(t);
            all.add(String.valueOf(key));
            if (tab == null && key != null && (key.toString().equals(which) || key.getNamespace().equals(which))) {
                tab = t;
            }
        }
        if (tab == null) {
            throw new IllegalArgumentException("no creative tab " + which + " in " + all);
        }
        List<CreativeTabsScreenPage> pages = ObfuscationReflectionHelper.getPrivateValue(
                CreativeModeInventoryScreen.class, s, "pages");
        CreativeTabsScreenPage page = null;
        for (CreativeTabsScreenPage p : pages) {
            if (p.getVisibleTabs().contains(tab)) {
                page = p;
            }
        }
        if (page == null) {
            throw new IllegalStateException("tab " + which + " is on no page");
        }
        s.setCurrentPage(page);
        int col = page.getColumn(tab);
        int x = s.getGuiLeft() + (tab.isAlignedRight() ? s.getXSize() - 27 * (7 - col) + 1 : 27 * col) + 13;
        int y = page.isTop(tab) ? s.getGuiTop() - 16 : s.getGuiTop() + s.getYSize() + 16;
        s.mouseClicked(x, y, 0);
        s.mouseReleased(x, y, 0);
        return "tab=" + BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab) + " page=" + (pages.indexOf(page) + 1) + "/"
                + pages.size() + " click=" + x + "," + y;
    }

    /** 当前容器界面里第一个放着该物品的格子前后两格的物品（看创造栏里的排列位置）。 */
    static String neighbors(Minecraft mc, String itemId) {
        if (!(mc.screen instanceof AbstractContainerScreen<?> s)) {
            throw new IllegalStateException("no container screen is open");
        }
        List<Slot> slots = s.getMenu().slots;
        for (int i = 0; i < slots.size(); i++) {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(slots.get(i).getItem().getItem());
            if (!slots.get(i).getItem().isEmpty() && key != null && key.toString().equals(itemId)) {
                return "prev=" + itemAt(slots, i - 1) + " next=" + itemAt(slots, i + 1);
            }
        }
        throw new IllegalStateException("no slot with " + itemId);
    }

    private static String itemAt(List<Slot> slots, int i) {
        if (i < 0 || i >= slots.size() || slots.get(i).getItem().isEmpty()) {
            return "none";
        }
        return String.valueOf(ForgeRegistries.ITEMS.getKey(slots.get(i).getItem().getItem()));
    }

    /** 当前容器界面里第一个 / 最后一个放着该物品的格子的中心（GUI 坐标）。 */
    static double[] slotOf(Minecraft mc, String itemId, String which) {
        if (!(mc.screen instanceof AbstractContainerScreen<?> s)) {
            throw new IllegalStateException("no container screen is open");
        }
        Slot found = null;
        for (Slot slot : s.getMenu().slots) {
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(slot.getItem().getItem());
            if (!slot.getItem().isEmpty() && key != null && key.toString().equals(itemId)) {
                found = slot;
                if (!which.equalsIgnoreCase("last")) {
                    break;
                }
            }
        }
        if (found == null) {
            throw new IllegalStateException("no slot with " + itemId);
        }
        return new double[]{s.getGuiLeft() + found.x + 8, s.getGuiTop() + found.y + 8};
    }
}
