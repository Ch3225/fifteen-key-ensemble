package io.github.ch3225.fifteenkey.score.client;

import io.github.ch3225.fifteenkey.platform.ClientPlatform;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/** 客户端：收到预置列表后保存，并在列表变了时重建创造栏（只在客户端调用）。 */
public final class PresetScoreClient {
    private static final Logger LOGGER = LogUtils.getLogger();

    private PresetScoreClient() {
    }

    /** 列表变了、但还没重建创造栏（登录时玩家还没进世界，要等到进了世界再建）。 */
    private static boolean dirty;
    private static boolean tickHooked;

    public static void onList(List<PresetScores.Summary> list) {
        if (PresetScoreManager.setClientList(list)) {
            dirty = true;
            if (!tickHooked) {
                tickHooked = true;
                ClientPlatform.onClientTickEnd(PresetScoreClient::onClientTick);
            }
        }
    }

    /** 每个客户端 tick 看一眼：列表有变、玩家已经在世界里时才重建（一次）。 */
    private static void onClientTick() {
        if (!dirty) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }
        dirty = false;
        rebuildCreativeTabs();
    }

    /**
     * 强制重建创造栏内容。原版只在「特性集 / 权限 / 注册表提供者对象」变了才重建，{@code /reload} 后这三样都没变，
     * 所以换一个新的包装提供者对象（内容仍指向真正的注册表）让它认为变了。
     * 玩家下次打开创造栏界面时原版会拿真提供者再重建一次，结果相同。
     */
    public static void rebuildCreativeTabs() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        if (mc.player == null || conn == null) {
            return;
        }
        HolderLookup.Provider real = conn.registryAccess();
        HolderLookup.Provider wrapper = new HolderLookup.Provider() {
            @Override
            public <T> Optional<HolderLookup.RegistryLookup<T>> lookup(ResourceKey<? extends Registry<? extends T>> key) {
                return real.lookup(key);
            }
        };
        try {
            boolean perms = mc.options.operatorItemsTab().get() && mc.player.canUseGameMasterBlocks();
            CreativeModeTabs.tryRebuildTabContents(conn.enabledFeatures(), perms, wrapper);
        } catch (RuntimeException e) {
            LOGGER.warn("Rebuilding creative tabs after preset sync failed", e);
        }
    }
}
