package io.github.ch3225.fifteenkey.platform;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;

import java.util.function.Supplier;

/** 已注册的对象；公共代码只用 {@link #get()}（对应 Forge 的 RegistryObject）。 */
public record Reg<T>(T value) implements Supplier<T> {
    @Override
    public T get() {
        return value;
    }

    /** 立刻注册为 {@code fifteen_key_ensemble:<name>}。 */
    public static <V, T extends V> Reg<T> of(Registry<V> registry, String name, T value) {
        Registry.register(registry, new ResourceLocation(KeyboardTheme.MOD_ID, name), value);
        return new Reg<>(value);
    }
}
