package io.github.ch3225.fifteenkey.musicbox;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 合奏音乐盒的暂存区（决策 #13）：谱子被拿走（或换成声部更少的谱）时，声部格里的乐器搬到这里。
 * 18 格（够放下 18 个声部的乐器）；玩家只能取出，不能手动放进去（{@link MusicBoxMenu.StagingSlot#mayPlace}）；
 * 暂存区不空的时候谱子格不收新的总谱 / 乐谱。和 {@link MusicBoxInventory} 一样只给界面用，不实现物品能力，漏斗碰不到。
 * 破坏方块时全部掉出。
 */
public class MusicBoxStaging implements Container {
    /** 存档键（一个子标签，里面是 ContainerHelper 的格式）。 */
    static final String KEY = "Staging";
    public static final int SIZE = MusicBoxRules.MAX_PARTS;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    private final MusicBoxBlockEntity owner;

    MusicBoxStaging(MusicBoxBlockEntity owner) {
        this.owner = owner;
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) {
            if (!s.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < SIZE ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        ItemStack r = ContainerHelper.removeItem(items, slot, count);
        if (!r.isEmpty()) {
            setChanged();
        }
        return r;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        setChanged();
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    /** 手动放不进去（只有方块自己搬进来）；给自动化 / 别的调用方的保险，界面格子另有自己的 mayPlace。 */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return false;
    }

    @Override
    public void setChanged() {
        owner.onStagingChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(owner, player);
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    /** 放进第一个空格（静默，不通知方块实体——调用方自己通知）；没有空格时 false。 */
    boolean addQuiet(ItemStack stack) {
        for (int i = 0; i < SIZE; i++) {
            if (items.get(i).isEmpty()) {
                items.set(i, stack);
                return true;
            }
        }
        return false;
    }

    void save(CompoundTag tag, HolderLookup.Provider registries) {
        if (isEmpty()) {
            return;
        }
        CompoundTag sub = new CompoundTag();
        ContainerHelper.saveAllItems(sub, items, registries);
        tag.put(KEY, sub);
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        items.clear();
        if (tag.contains(KEY, Tag.TAG_COMPOUND)) {
            ContainerHelper.loadAllItems(tag.getCompound(KEY), items, registries);
        }
    }
}
