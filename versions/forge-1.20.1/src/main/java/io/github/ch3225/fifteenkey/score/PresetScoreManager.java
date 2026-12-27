package io.github.ch3225.fifteenkey.score;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.platform.Platform;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 预置总谱（数据驱动）：{@code data/<命名空间>/preset_scores/<id>.json}，格式见 docs/preset-scores.md。
 *
 * <p>服务端：数据包重载时（开服 / {@code /reload}）扫描所有命名空间下的这个目录，逐个用 {@link PresetScores#parse} 解析；
 * 某个文件有错就记一条带文件名和行号的警告并跳过，其它照常加载。预置 id 是 {@code 命名空间:路径}（不含 .json），
 * 如 {@code fifteen_key_ensemble:twinkle}。mod 自带的两首放在 jar 里，数据包可以新增，也可以用同名文件覆盖。</p>
 *
 * <p>客户端：登录和 {@code /reload} 之后服务端发来概要列表（{@link PresetNetwork}），存在 {@link #clientList()}，
 * 创造栏据此放物品、显示名字和提示。两个静态表互相独立：单人游戏里两个都有，专用服务端只有前者，纯客户端只有后者。</p>
 */
public final class PresetScoreManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUFFIX = ".json";

    /** 一个已加载的预置：解析好的乐谱和概要。 */
    public record Entry(Score score, PresetScores.Summary summary) {
    }

    /** 服务端已加载的预置（按 id 排序，只读）。 */
    private static volatile Map<String, Entry> loaded = Map.of();
    /** 客户端从服务端同步来的概要（按服务端顺序，只读）。 */
    private static volatile List<PresetScores.Summary> clientList = List.of();

    private PresetScoreManager() {
    }

    /** 在 mod 构造器里调用（两端）。 */
    public static void register() {
        Platform.addServerReloadListener(new ResourceLocation(KeyboardTheme.MOD_ID, "preset_scores"), Listener::new);
        Platform.onDatapackSync(PresetScoreManager::onDatapackSync);
        Platform.onServerStopped(PresetScoreManager::onServerStopped);
    }

    // ======================= 服务端 =======================

    /** 服务端已加载的预置；没有时 null。 */
    public static @Nullable Entry get(String id) {
        return loaded.get(id);
    }

    /** 服务端已加载的全部概要（按 id 排序）。 */
    public static List<PresetScores.Summary> summaries() {
        List<PresetScores.Summary> l = new ArrayList<>(loaded.size());
        for (Entry e : loaded.values()) {
            l.add(e.summary());
        }
        return l;
    }

    /**
     * 用一批「预置 id → 文件内容」替换已加载的预置：逐个解析，出错的记警告并跳过。返回加载成功的数目。
     * 数据包重载走这里；GameTest 也直接调它。{@code texts} 的 key 是预置 id，文件名在警告里用 {@code id + ".json"}。
     */
    public static int load(Map<String, String> texts) {
        Map<String, Entry> out = new TreeMap<>();
        for (Map.Entry<String, String> e : texts.entrySet()) {
            String id = e.getKey();
            try {
                Score s = PresetScores.parse(e.getValue(), id + SUFFIX);
                out.put(id, new Entry(s, PresetScores.summarize(id, s, PresetScores.credit(e.getValue(), id + SUFFIX))));
            } catch (RuntimeException ex) {
                // PresetFormatException 的消息已含文件名和行号
                LOGGER.warn("Skipping preset score {}: {}", id, ex.getMessage());
            }
        }
        loaded = Collections.unmodifiableMap(out);
        LOGGER.info("Loaded {} preset score(s) ({} file(s) found)", out.size(), texts.size());
        return out.size();
    }

    /** 当前已加载的预置（测试用：改之前存下来，之后 {@link #restore}）。 */
    public static Map<String, Entry> snapshot() {
        return loaded;
    }

    /** 还原 {@link #snapshot} 存下的预置表（测试用）。 */
    public static void restore(Map<String, Entry> saved) {
        loaded = saved;
    }

    /** 数据包重载监听器：prepare 读文件（可在后台线程），apply 解析并替换。 */
    static final class Listener extends SimplePreparableReloadListener<Map<String, String>> {
        @Override
        protected Map<String, String> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<String, String> texts = new TreeMap<>();
            String prefix = PresetScores.DATA_DIR + "/";
            for (Map.Entry<ResourceLocation, Resource> e : manager.listResources(PresetScores.DATA_DIR,
                    rl -> rl.getPath().endsWith(SUFFIX)).entrySet()) {
                ResourceLocation rl = e.getKey();
                String path = rl.getPath();
                String name = path.substring(prefix.length(), path.length() - SUFFIX.length());
                try (InputStream in = e.getValue().open()) {
                    texts.put(rl.getNamespace() + ":" + name, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    LOGGER.warn("Cannot read preset score {}: {}", rl, ex.getMessage());
                }
            }
            return texts;
        }

        @Override
        protected void apply(Map<String, String> texts, ResourceManager manager, ProfilerFiller profiler) {
            load(texts);
        }
    }

    private static void onDatapackSync(List<ServerPlayer> players) {
        List<PresetScores.Summary> list = summaries();
        for (ServerPlayer p : players) {
            PresetNetwork.send(p, list);
        }
    }

    private static void onServerStopped() {
        loaded = Map.of();
    }

    // ======================= 客户端 =======================

    /** 客户端同步到的概要列表。 */
    public static List<PresetScores.Summary> clientList() {
        return clientList;
    }

    /** 客户端收到新列表；返回是否和原来不同。 */
    public static boolean setClientList(List<PresetScores.Summary> list) {
        List<PresetScores.Summary> copy = List.copyOf(list);
        boolean changed = !copy.equals(clientList);
        clientList = copy;
        return changed;
    }

    /** 概要：服务端表优先，其次客户端表；都没有时 null（未知预置）。 */
    public static @Nullable PresetScores.Summary summaryOf(String id) {
        Entry e = loaded.get(id);
        if (e != null) {
            return e.summary();
        }
        for (PresetScores.Summary s : clientList) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return null;
    }
}
