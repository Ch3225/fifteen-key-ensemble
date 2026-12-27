package io.github.ch3225.fifteenkey.core.library;

import java.util.Objects;
import java.util.UUID;

/**
 * 曲库的主人：一个玩家。认人只看 {@code id}；{@code name} 是角色名，用来给文件夹起名、写在署了名的总谱上。
 */
public record Owner(UUID id, String name) {
    public Owner {
        Objects.requireNonNull(id, "id");
        name = name == null ? "" : name;
    }
}
