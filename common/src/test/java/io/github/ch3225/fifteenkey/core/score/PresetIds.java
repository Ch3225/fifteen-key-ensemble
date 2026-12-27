package io.github.ch3225.fifteenkey.core.score;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** 测试用：随 mod 发的全部预置曲的 id（按资源目录里的文件列出来，新加的曲子自动算进去）。 */
public final class PresetIds {
    private PresetIds() {
    }

    public static List<String> all() {
        URL dir = PresetScores.class.getResource(PresetScores.RESOURCE_DIR);
        if (dir == null) {
            throw new IllegalStateException("preset folder is not on the class path: " + PresetScores.RESOURCE_DIR);
        }
        try (Stream<Path> files = Files.list(Path.of(dir.toURI()))) {
            List<String> ids = files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".json"))
                    .map(f -> f.substring(0, f.length() - 5)).sorted().toList();
            if (ids.size() < PresetScores.BUILTIN_IDS.size()) {
                throw new IllegalStateException("only " + ids.size() + " presets found in " + dir);
            }
            return ids;
        } catch (Exception e) {
            throw new IllegalStateException("cannot list the presets in " + dir, e);
        }
    }
}
