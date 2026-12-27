package io.github.ch3225.fifteenkey.selftest;

import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.nio.file.Path;

/**
 * 客户端自检辅助 mod（只在开发时手动放进 mods，不发布）。
 *
 * <p>只有在客户端、且设置了 JVM 属性 {@code fifteen_key_ensemble.selftest}（= 工作目录）时才动作：游戏加载完后打开编辑器、
 * 按 {@code <目录>/script.txt} 回放输入、截图到 {@code <目录>/shots/}、结果写到 {@code <目录>/result.txt}，然后退出游戏。
 * 没有这个属性时什么都不做（不注册任何事件）。细节见 {@link SelfTestRunner} 和 docs/notes/selftest-notes.md。</p>
 */
@Mod(SelfTestMod.MOD_ID)
public final class SelfTestMod {
    public static final String MOD_ID = "fifteen_key_ensemble_selftest";
    public static final String PROPERTY = "fifteen_key_ensemble.selftest";

    public SelfTestMod() {
        String dir = System.getProperty(PROPERTY);
        if (dir == null || dir.isBlank() || FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        LogUtils.getLogger().info("Self-test enabled, working directory {}", dir);
        SelfTestRunner.install(Path.of(dir.trim()));
    }
}
