package io.github.ch3225.fifteenkey.core;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 测试和离线截图用到的工程内资源在哪里：从当前目录一层层往上找 common/src/main/resources，不写死某台机器上的路径。
 * 在工程根目录或 versions 下任何一个工程的目录里运行都能找到；在别处运行用系统属性指定。
 */
public final class TestPaths {
    private static final Path ASSETS = Path.of("common", "src", "main", "resources", "assets", "fifteen_key_ensemble");

    private TestPaths() {
    }

    /** assets/fifteen_key_ensemble 目录；系统属性 fifteen_key_ensemble.assetsDir 可改。 */
    public static Path assets() {
        String set = System.getProperty("fifteen_key_ensemble.assetsDir");
        if (set != null) {
            return Path.of(set);
        }
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path found = dir.resolve(ASSETS);
            if (Files.isDirectory(found)) {
                return found;
            }
        }
        // 找不到时给出相对路径，用到它的地方会报出是哪个文件不存在
        return ASSETS;
    }

    /** 语言文件目录；系统属性 fifteen_key_ensemble.langDir 可改。 */
    public static Path langDir() {
        String set = System.getProperty("fifteen_key_ensemble.langDir");
        return set != null ? Path.of(set) : assets().resolve("lang");
    }

    /** 音乐符号图集。 */
    public static Path glyphAtlas() {
        return assets().resolve("textures").resolve("gui").resolve("score").resolve("glyphs.png");
    }
}
