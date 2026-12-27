package io.github.ch3225.fifteenkey.musicbox;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 音乐盒的格子（19 格，见 {@link MusicBoxRules}）。只给界面用：方块实体本身不实现 {@link Container}，
 * 所以漏斗等自动化碰不到它（原版音乐盒也不能用漏斗放东西）。内容变了就告诉方块实体。
 */
public class MusicBoxInventory implements Container {
    private final NonNullList<ItemStack> items = NonNullList.withSize(MusicBoxRules.SLOT_COUNT, ItemStack.EMPTY);
    private final MusicBoxBlockEntity owner;

    MusicBoxInventory(MusicBoxBlockEntity owner) {
        this.owner = owner;
    }

    @Override
    public int getContainerSize() {
        return items.size();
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
        return slot >= 0 && slot < items.size() ? items.get(slot) : ItemStack.EMPTY;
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

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == MusicBoxRules.SCORE_SLOT) {
            return MusicBoxRules.acceptsInScoreSlot(stack) && owner.staging().isEmpty(); // 暂存区不空：先取走里面的乐器
        }
        return MusicBoxRules.isInstrument(stack) && slot <= MusicBoxRules.usableSlots(getItem(MusicBoxRules.SCORE_SLOT));
    }

    @Override
    public void setChanged() {
        owner.onInventoryChanged();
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

    /** 静默改一格（不触发“内容变了”）：一次要改几格时用，调用方全部改完后自己负责通知。 */
    void setQuiet(int slot, ItemStack stack) {
        items.set(slot, stack);
    }

    /** 存档（不触发“内容变了”）。 */
    void save(CompoundTag tag, HolderLookup.Provider registries) {
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    /** 读档（不触发“内容变了”）。 */
    void load(CompoundTag tag, HolderLookup.Provider registries) {
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
    }

    /** 当前内容的拷贝（比较“播放开始后内容有没有变”用）。 */
    NonNullList<ItemStack> snapshot() {
        NonNullList<ItemStack> out = NonNullList.withSize(items.size(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) {
            out.set(i, items.get(i).copy());
        }
        return out;
    }

    boolean matches(NonNullList<ItemStack> snapshot) {
        for (int i = 0; i < items.size(); i++) {
            if (!ItemStack.matches(items.get(i), snapshot.get(i))) {
                return false;
            }
        }
        return true;
    }
}
