package io.github.ch3225.fifteenkey.score;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * 我们自己的物品数据（结构与 1.20.1 的物品 NBT 相同），存在 {@code minecraft:custom_data} 组件里。
 *
 * <p><b>注意</b>：{@link #get} 返回的是<b>副本</b>（{@link CustomData} 不可变）。改过之后必须用 {@link #set} 写回，
 * 否则改动丢失。写回之后，手里的旧副本与物品不再有关系；别处写过之后要重新 {@link #get}。</p>
 */
public final class ItemNbt {
    private ItemNbt() {
    }

    /** 物品数据的副本；没有时 null。 */
    public static @Nullable CompoundTag get(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.copyTag();
    }

    /** 物品数据本身，不复制：<b>只读</b>，绝不能改（给每 tick 的便宜检查用）。没有时 null。 */
    @SuppressWarnings("deprecation")
    public static @Nullable CompoundTag peek(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.getUnsafe();
    }

    /** 有数据且含这个键（不复制整份数据，给每 tick 的便宜检查用）。 */
    public static boolean contains(ItemStack stack, String key) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(key);
    }

    /** 写回物品数据；空的数据 = 去掉组件。 */
    public static void set(ItemStack stack, CompoundTag tag) {
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }
}
