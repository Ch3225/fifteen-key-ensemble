package io.github.ch3225.fifteenkey.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 服务端（两端通用）和加载器相关的事件挂接。Fabric 工程里有同名同签名的实现。 */
public final class Platform {
    private Platform() {
    }

    /** 右键方块：返回 null = 不管；否则取消原行为并以返回值作为结果（两端都会调用）。 */
    public interface BlockInteraction {
        @Nullable InteractionResult interact(Player player, Level level, InteractionHand hand, BlockPos pos);
    }

    /** 玩家开始看到一个区块（区块数据已经发给它）。 */
    public interface ChunkWatcher {
        void watch(ServerPlayer player, ServerLevel level, ChunkPos pos);
    }

    /** 实体放下了一个方块（服务端）。 */
    public interface BlockPlaced {
        void placed(ServerLevel level, BlockPos pos, BlockState state);
    }

    public static void onServerTickEnd(Runnable task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ServerTickEvent.class, e -> {
            if (e.phase == TickEvent.Phase.END) {
                task.run();
            }
        });
    }

    public static void onServerStopped(Runnable task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, e -> task.run());
    }

    public static void onPlayerLoggedOut(Consumer<Player> task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerLoggedOutEvent.class,
                e -> task.accept(e.getEntity()));
    }

    public static void onStartTracking(BiConsumer<ServerPlayer, Entity> task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.StartTracking.class, e -> {
            if (e.getEntity() instanceof ServerPlayer player) {
                task.accept(player, e.getTarget());
            }
        });
    }

    public static void onChunkWatch(ChunkWatcher task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ChunkWatchEvent.Watch.class,
                e -> task.watch(e.getPlayer(), e.getLevel(), e.getPos()));
    }

    public static void onLevelUnload(Consumer<ServerLevel> task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, e -> {
            if (e.getLevel() instanceof ServerLevel level) {
                task.accept(level);
            }
        });
    }

    public static void onRightClickBlock(BlockInteraction task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.RightClickBlock.class, e -> {
            InteractionResult result = task.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getPos());
            if (result != null) {
                e.setCanceled(true);
                e.setCancellationResult(result);
            }
        });
    }

    public static void onBlockPlaced(BlockPlaced task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.EntityPlaceEvent.class, e -> {
            if (e.getLevel() instanceof ServerLevel level) {
                task.placed(level, e.getPos(), e.getPlacedBlock());
            }
        });
    }

    /** 当前运行的服务器；没有时 null。 */
    public static @Nullable MinecraftServer currentServer() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    /** 服务端数据包重载监听器。 */
    public static void addServerReloadListener(ResourceLocation id, Supplier<PreparableReloadListener> factory) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AddReloadListenerEvent.class,
                e -> e.addListener(factory.get()));
    }

    /** 要把数据包内容同步给一批玩家时（登录：一个；/reload：全部在线）。 */
    public static void onDatapackSync(Consumer<List<ServerPlayer>> task) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, OnDatapackSyncEvent.class, e -> {
            ServerPlayer one = e.getPlayer();
            task.accept(one != null ? List.of(one) : e.getPlayerList().getPlayers());
        });
    }

    /** 游戏目录（单人 = 客户端的游戏目录，专用服务器 = 服务器的运行目录）；曲库放在它下面。 */
    public static java.nio.file.Path gameDir() {
        return net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get();
    }
}
