package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.score.MusicSheets;
import io.github.ch3225.fifteenkey.core.SheetRef;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 找玩家身上的 Music Maker 乐谱：副手那张排第一，然后是背包里的（同一份数据只列一次）。 */
final class SheetFinder {
    private static final String SHEET_CLASS = "xerca.xercamusic.common.item.ItemMusicSheet";

    private SheetFinder() {
    }

    static List<SheetRef> find() {
        List<SheetRef> out = new ArrayList<>();
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return out;
        }
        Set<UUID> seen = new HashSet<>();
        add(out, seen, player.getOffhandItem(), true);
        for (ItemStack stack : player.getInventory().items) {
            add(out, seen, stack, false);
        }
        return out;
    }

    private static void add(List<SheetRef> out, Set<UUID> seen, ItemStack stack, boolean offhand) {
        if (stack.isEmpty() || !SHEET_CLASS.equals(stack.getItem().getClass().getName())) {
            return;
        }
        CompoundTag tag = MusicSheets.tag(stack);
        if (tag == null || !tag.hasUUID("id")) {
            return; // 空白乐谱
        }
        UUID id = tag.getUUID("id");
        if (!seen.add(id)) {
            return;
        }
        int bps = tag.contains("bps") ? tag.getByte("bps") : 8;
        int hl = tag.contains("hl") ? tag.getByte("hl") : 12;
        String title = tag.getString("title");
        if (title.isEmpty()) {
            title = stack.getHoverName().getString();
        }
        out.add(new SheetRef(id, tag.getInt("ver"), Math.max(1, bps), hl, title, offhand));
    }
}
