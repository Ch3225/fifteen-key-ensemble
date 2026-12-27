package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.platform.Platform;
import io.github.ch3225.fifteenkey.core.library.ScoreFiles;
import io.github.ch3225.fifteenkey.core.library.Library;
import net.minecraft.nbt.NbtAccounter;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端的总谱内容存储：每张总谱一个压缩 NBT 文件 {@code <存档>/fifteen_key_ensemble/scores/<uuid>.nbt}，
 * 内容为 {@link ScoreCodec#encode} 的结果（经 {@link NbtTree} 转成 NBT）。
 * 写入先写临时文件再移动，避免写到一半时存档损坏。带一个小的内存缓存，服务器停止时清空。
 *
 * <p>署了名的曲子不在世界里，在游戏目录下的曲库（{@link #library()}，决策 #46～#48）：{@link #load} 先查曲库再查世界里的草稿；
 * 曲库里的编号不能用 {@link #save} / {@link #delete} 动，只能通过 {@link Library} 的方法。</p>
 *
 * 只在服务端线程使用。
 */
public final class ScoreStorage {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CACHE_SIZE = 64;

    private static ScoreStorage instance;

    private final MinecraftServer server;
    private final Path dir;
    private final Library library;
    /** 曲库里读不出来的曲子 → 读失败时的版本号：物品每 tick 跟着变时不反复读、不刷日志。 */
    private final Map<UUID, Integer> failedRevs = new HashMap<>();
    private final Map<UUID, Score> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Score> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private ScoreStorage(MinecraftServer server) {
        this.server = server;
        this.dir = server.getWorldPath(LevelResource.ROOT).resolve("fifteen_key_ensemble").resolve("scores");
        this.library = new Library(Platform.gameDir().resolve("fifteen_key_ensemble"), FILES,
                System::currentTimeMillis, LOGGER::warn);
    }

    /** 曲库：每个玩家署过名的曲子（游戏目录下，世界之上）。 */
    public Library library() {
        return library;
    }

    /** 曲库里这首更新之后调用：从缓存里清掉旧内容。 */
    public void evict(UUID id) {
        cache.remove(id);
        failedRevs.remove(id);
    }

    /** 曲库里这首的这个版本是不是已经读失败过。 */
    boolean failedBefore(UUID id, int rev) {
        Integer failed = failedRevs.get(id);
        return failed != null && failed == rev;
    }

    /** 当前服务器的存储（换了服务器实例时重新建立）。 */
    public static synchronized ScoreStorage get(MinecraftServer server) {
        if (instance == null || instance.server != server) {
            instance = new ScoreStorage(server);
        }
        return instance;
    }

    /** 服务器停止时调用：丢掉缓存。 */
    public static synchronized void clear() {
        instance = null;
    }

    private Path file(UUID id) {
        return dir.resolve(id + ".nbt");
    }

    /**
     * 读一张总谱：先查曲库（署了名的，连回收站），没有再读世界里的草稿。
     * 不存在或读不出来时返回 null（读不出来会记日志）。
     */
    public Score load(UUID id) {
        Score cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        if (library.contains(id)) {
            try {
                Score score = library.load(id);
                if (score != null) {
                    cache.put(id, score);
                    failedRevs.remove(id);
                }
                return score;
            } catch (IOException e) {
                failedRevs.put(id, library.rev(id));
                LOGGER.error("Cannot read signed score {} from the library", id, e);
                return null;
            }
        }
        Path f = file(id);
        if (!Files.isRegularFile(f)) {
            return null;
        }
        try {
            Score score = FILES.read(f);
            cache.put(id, score);
            return score;
        } catch (IOException e) {
            LOGGER.error("Cannot read score {} from {}", id, f, e);
            return null;
        }
    }

    /**
     * 保存（覆盖）一张世界里的总谱。曲库里的编号不能这样改：返回 false 并记日志。
     *
     * @return 是否写成功（失败会记日志）
     */
    public boolean save(UUID id, Score score) {
        if (library.contains(id)) {
            LOGGER.error("Refusing to overwrite signed score {}: it belongs to the library", id);
            return false;
        }
        Path f = file(id);
        try {
            Files.createDirectories(dir);
            FILES.write(f, score);
            cache.put(id, score);
            return true;
        } catch (IOException e) {
            LOGGER.error("Cannot write score {} to {}", id, f, e);
            return false;
        }
    }

    /** 压缩 NBT 文件的读写，世界里的草稿和曲库共用。读得到但内容坏了时抛 CorruptException，其它失败抛 IOException。 */
    private static final ScoreFiles FILES = new ScoreFiles() {
        @Override
        public Score read(Path file) throws IOException {
            byte[] bytes = Files.readAllBytes(file); // 这一步失败 = 暂时读不到，原样抛
            try {
                CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
                return ScoreCodec.decode(NbtTree.toTree(tag));
            } catch (IOException | RuntimeException e) {
                throw new CorruptException("Bad score data in " + file, e);
            }
        }

        @Override
        public void write(Path file, Score score) throws IOException {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try {
                CompoundTag tag = NbtTree.toNbt(ScoreCodec.encode(score));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                NbtIo.writeCompressed(tag, bytes);
                try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                    ByteBuffer buf = ByteBuffer.wrap(bytes.toByteArray());
                    while (buf.hasRemaining()) {
                        out.write(buf);
                    }
                    out.force(true); // 改名之前先落到磁盘：突然断电也不会留下空文件
                }
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException e) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // 临时文件删不掉也不影响已有数据
                }
                throw e instanceof IOException io ? io : new IOException("Cannot encode score for " + file, e);
            }
        }
    };

    /** 删除一张世界里的总谱（不存在时什么都不做）；曲库里的编号不动。 */
    public void delete(UUID id) {
        if (library.contains(id)) {
            return;
        }
        cache.remove(id);
        Path f = file(id);
        try {
            Files.deleteIfExists(f);
        } catch (NoSuchFileException ignored) {
            // 已经没有了
        } catch (IOException e) {
            LOGGER.error("Cannot delete score file {}", f, e);
        }
    }
}
