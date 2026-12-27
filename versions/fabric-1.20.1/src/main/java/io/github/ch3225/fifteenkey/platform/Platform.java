package io.github.ch3225.fifteenkey.platform;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 服务端（两端通用）和加载器相关的事件挂接。Forge 工程里有同名同签名的实现。 */
public final class Platform {
    private static final List<BiConsumer<ServerPlayer, Entity>> START_TRACKING = new CopyOnWriteArrayList<>();
    private static final List<ChunkWatcher> CHUNK_WATCH = new CopyOnWriteArrayList<>();
    private static final List<BlockPlaced> BLOCK_PLACED = new CopyOnWriteArrayList<>();
    private static volatile @Nullable MinecraftServer server;

    static {
        ServerLifecycleEvents.SERVER_STARTING.register(s -> server = s);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> server = null);
    }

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
        ServerTickEvents.END_SERVER_TICK.register(s -> task.run());
    }

    public static void onServerStopped(Runnable task) {
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> task.run());
    }

    public static void onPlayerLoggedOut(Consumer<Player> task) {
        // 断线事件可能在网络线程触发：切回服务端线程（已经在服务端线程时立即执行）
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
            ServerPlayer player = handler.player;
            s.execute(() -> task.accept(player));
        });
    }

    public static void onStartTracking(BiConsumer<ServerPlayer, Entity> task) {
        START_TRACKING.add(task);
    }

    public static void onChunkWatch(ChunkWatcher task) {
        CHUNK_WATCH.add(task);
    }

    public static void onLevelUnload(Consumer<ServerLevel> task) {
        ServerWorldEvents.UNLOAD.register((s, level) -> task.accept(level));
    }

    public static void onRightClickBlock(BlockInteraction task) {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            InteractionResult result = task.interact(player, level, hand, hit.getBlockPos());
            return result == null ? InteractionResult.PASS : result;
        });
    }

    public static void onBlockPlaced(BlockPlaced task) {
        BLOCK_PLACED.add(task);
    }

    // ======================= 由 mixin 触发 =======================

    public static void fireStartTracking(ServerPlayer player, Entity target) {
        for (BiConsumer<ServerPlayer, Entity> task : START_TRACKING) {
            task.accept(player, target);
        }
    }

    public static void fireChunkWatch(ServerPlayer player, ServerLevel level, ChunkPos pos) {
        for (ChunkWatcher task : CHUNK_WATCH) {
            task.watch(player, level, pos);
        }
    }

    public static void fireBlockPlaced(ServerLevel level, BlockPos pos, BlockState state) {
        for (BlockPlaced task : BLOCK_PLACED) {
            task.placed(level, pos, state);
        }
    }

    // ======================= 其它 =======================

    /** 当前运行的服务器；没有时 null。 */
    public static @Nullable MinecraftServer currentServer() {
        return server;
    }

    /** 服务端数据包重载监听器。 */
    public static void addServerReloadListener(ResourceLocation id, Supplier<PreparableReloadListener> factory) {
        PreparableReloadListener listener = factory.get();
        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(new IdentifiableResourceReloadListener() {
            @Override
            public ResourceLocation getFabricId() {
                return id;
            }

            @Override
            public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager manager,
                                                  ProfilerFiller prepareProfiler, ProfilerFiller applyProfiler,
                                                  Executor prepareExecutor, Executor applyExecutor) {
                return listener.reload(barrier, manager, prepareProfiler, applyProfiler, prepareExecutor, applyExecutor);
            }
        });
    }

    /** 要把数据包内容同步给一批玩家时（登录和 /reload：逐个玩家调用）。 */
    public static void onDatapackSync(Consumer<List<ServerPlayer>> task) {
        ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) -> task.accept(List.of(player)));
    }

    /** 游戏目录（单人 = 客户端的游戏目录，专用服务器 = 服务器的运行目录）；曲库放在它下面。 */
    public static java.nio.file.Path gameDir() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
    }
}
