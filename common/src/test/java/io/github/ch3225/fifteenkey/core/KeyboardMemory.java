package io.github.ch3225.fifteenkey.core;

import java.lang.reflect.Field;

/**
 * 测试用：FifteenKeyboard 记在 static 里的东西（两个开关、十五键的位置）整个进程共用。
 * 用例先把它们设成自己要的状态，才不受别的用例和运行顺序影响。
 */
final class KeyboardMemory {
    private KeyboardMemory() {
    }

    /** 两个开关直接设成给定的状态。 */
    static void switches(boolean beyond, boolean tracking) {
        set("beyond", beyond);
        set("tracking", tracking);
    }

    /** 回到刚进游戏时的样子：两个开关是默认状态，十五键的位置还没记过。 */
    static void fresh() {
        switches(FifteenKeyboard.BEYOND_AT_START, FifteenKeyboard.TRACKING_AT_START);
        set("rememberedPos", -1);
    }

    private static void set(String name, Object value) {
        try {
            Field f = FifteenKeyboard.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
