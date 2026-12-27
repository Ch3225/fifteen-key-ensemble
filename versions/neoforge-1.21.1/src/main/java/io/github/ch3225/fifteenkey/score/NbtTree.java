package io.github.ch3225.fifteenkey.score;

import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link io.github.ch3225.fifteenkey.core.score.ScoreCodec} 的中立树 ↔ NBT。
 * Integer↔IntTag、Long↔LongTag、String↔StringTag、byte[]↔ByteArrayTag、int[]↔IntArrayTag、
 * List（元素都是 Map）↔ListTag（元素都是 CompoundTag）、Map↔CompoundTag。
 * 数组都会拷贝，转换结果与输入不共享可变数据。
 */
public final class NbtTree {
    private NbtTree() {
    }

    /** 中立树 → CompoundTag。遇到不支持的值抛 {@link IllegalArgumentException}。 */
    public static CompoundTag toNbt(Map<String, ?> map) {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<String, ?> e : map.entrySet()) {
            tag.put(e.getKey(), toTag(e.getValue()));
        }
        return tag;
    }

    @SuppressWarnings("unchecked")
    private static Tag toTag(Object v) {
        if (v instanceof Integer i) return IntTag.valueOf(i);
        if (v instanceof Long l) return LongTag.valueOf(l);
        if (v instanceof String s) return StringTag.valueOf(s);
        if (v instanceof byte[] b) return new ByteArrayTag(b.clone());
        if (v instanceof int[] a) return new IntArrayTag(a.clone());
        if (v instanceof Map<?, ?> m) return toNbt((Map<String, ?>) m);
        if (v instanceof List<?> list) {
            ListTag out = new ListTag();
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m)) {
                    throw new IllegalArgumentException("list element is not a compound: " + o);
                }
                out.add(toNbt((Map<String, ?>) m));
            }
            return out;
        }
        throw new IllegalArgumentException("unsupported value " + (v == null ? "null" : v.getClass().getName()));
    }

    /** CompoundTag → 中立树。遇到不支持的标签抛 {@link IllegalArgumentException}。 */
    public static Map<String, Object> toTree(CompoundTag tag) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) {
            out.put(key, fromTag(tag.get(key)));
        }
        return out;
    }

    private static Object fromTag(Tag t) {
        if (t instanceof IntTag i) return i.getAsInt();
        if (t instanceof LongTag l) return l.getAsLong();
        if (t instanceof StringTag s) return s.getAsString();
        if (t instanceof ByteArrayTag b) return b.getAsByteArray().clone();
        if (t instanceof IntArrayTag a) return a.getAsIntArray().clone();
        if (t instanceof ShortTag s) return (int) s.getAsShort();
        if (t instanceof ByteTag b) return (int) b.getAsByte();
        if (t instanceof CompoundTag c) return toTree(c);
        if (t instanceof ListTag list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Tag e : list) {
                if (!(e instanceof CompoundTag c)) {
                    throw new IllegalArgumentException("list element is not a compound: " + e);
                }
                out.add(toTree(c));
            }
            return out;
        }
        throw new IllegalArgumentException("unsupported tag " + (t == null ? "null" : t.getClass().getName()));
    }
}
