package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 加载器相关的入口（Fabric 实现，签名与 NeoForge 版相同）：注册、网络收发、取服务器。
 * 事件订阅在 {@link FabricEvents} / {@link FabricClientEvents}。
 */
public final class Platform {
    /** S→C 消息的类型和处理方法；接收端由 {@link ClientNet} 在客户端登记。 */
    record ClientReceiver<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
    }

    static final List<ClientReceiver<?>> CLIENT_RECEIVERS = new ArrayList<>();
    /** 客户端的发送方法，由 {@link ClientNet} 装上（专用服务器上保持 null）。 */
    static @Nullable Consumer<CustomPacketPayload> toServer;
    static String protocol = "1";
    private static volatile @Nullable MinecraftServer server;

    static {
        ServerLifecycleEvents.SERVER_STARTING.register(s -> server = s);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> server = null);
    }

    private Platform() {
    }

    // ======================= 注册 =======================

    /** 立刻注册为 {@code fifteen_key_ensemble:<name>}。 */
    public static <R, T extends R> Supplier<T> register(Registry<R> registry, String name, Supplier<T> factory) {
        T value = factory.get();
        Registry.register(registry, ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, name), value);
        // 方块 → 物品的对应表：原版在注册物品时填，直接用 Registry.register 不会填
        if (value instanceof BlockItem blockItem) {
            blockItem.registerBlocks(Item.BY_BLOCK, blockItem);
        }
        return () -> value;
    }

    public static <T extends BlockEntity> BlockEntityType<T> blockEntityType(
            BiFunction<BlockPos, BlockState, T> factory, Block block) {
        return FabricBlockEntityTypeBuilder.<T>create(factory::apply, block).build();
    }

    public static <M extends AbstractContainerMenu> MenuType<M> menuType(BiFunction<Integer, Inventory, M> factory) {
        return new MenuType<M>(factory::apply, FeatureFlags.VANILLA_SET);
    }

    /** 创造栏。Fabric 不能指定排在哪一栏后面，before 不起作用。 */
    public static CreativeModeTab creativeTab(Component title, Supplier<ItemStack> icon,
                                              ResourceKey<CreativeModeTab> before,
                                              BiConsumer<CreativeModeTab.ItemDisplayParameters, CreativeModeTab.Output> items) {
        return FabricItemGroup.builder()
                .title(title)
                .icon(icon)
                .displayItems(items::accept)
                .build();
    }

    public static <T extends CreativeModeTab> Supplier<T> registerTab(String name, Supplier<T> factory) {
        return register(BuiltInRegistries.CREATIVE_MODE_TAB, name, factory);
    }

    // ======================= 网络 =======================

    /** 协议版本：两端必须相同（登录时由 {@link Handshake} 核对）。在注册消息时设置。 */
    public static void protocolVersion(String version) {
        protocol = version;
    }

    /** S→C 消息；handler 在客户端主线程上执行（引用客户端类的代码要放在 lambda 里面）。 */
    public static <T extends CustomPacketPayload> void playToClient(CustomPacketPayload.Type<T> type,
                                                                    StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                                                                    Consumer<T> handler) {
        PayloadTypeRegistry.playS2C().register(type, codec);
        CLIENT_RECEIVERS.add(new ClientReceiver<>(type, handler));
    }

    /** C→S 消息；handler 在服务端主线程上执行。 */
    public static <T extends CustomPacketPayload> void playToServer(CustomPacketPayload.Type<T> type,
                                                                    StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                                                                    BiConsumer<T, ServerPlayer> handler) {
        PayloadTypeRegistry.playC2S().register(type, codec);
        ServerPlayNetworking.registerGlobalReceiver(type, (msg, context) -> handler.accept(msg, context.player()));
    }

    public static void sendToServer(CustomPacketPayload msg) {
        if (toServer != null) {
            toServer.accept(msg);
        }
    }

    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload msg) {
        ServerPlayNetworking.send(player, msg);
    }

    /** 发给正在跟踪这个实体的玩家，实体自己是玩家时也发给它。 */
    public static void sendToTrackingEntityAndSelf(Entity entity, CustomPacketPayload msg) {
        Set<ServerPlayer> players = new LinkedHashSet<>(PlayerLookup.tracking(entity));
        if (entity instanceof ServerPlayer self) {
            players.add(self);
        }
        for (ServerPlayer player : players) {
            sendToPlayer(player, msg);
        }
    }

    // ======================= 服务器 =======================

    /** 当前服务器；没有时 null。 */
    public static @Nullable MinecraftServer currentServer() {
        return server;
    }

    /** 游戏目录（单人 = 客户端的游戏目录，专用服务器 = 服务器的运行目录）；曲库放在它下面。 */
    public static java.nio.file.Path gameDir() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
    }
}
