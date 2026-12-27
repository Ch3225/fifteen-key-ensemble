package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 加载器相关的入口（NeoForge 实现）：注册、网络收发、取服务器。其余代码只用原版类和本类的方法，
 * 别的加载器（Fabric 1.21.1）换掉本文件即可。方法签名里不出现加载器的类型（{@link #init} 除外）。
 */
public final class Platform {
    private static IEventBus modBus;
    private static final Map<Registry<?>, DeferredRegister<?>> REGISTERS = new HashMap<>();
    private static final List<Consumer<PayloadRegistrar>> PAYLOADS = new ArrayList<>();
    private static String protocol = "1";

    private Platform() {
    }

    /** 在 mod 构造器里最先调用。 */
    public static void init(IEventBus bus) {
        modBus = bus;
        bus.addListener(Platform::onRegisterPayloads);
    }

    // ======================= 注册 =======================

    @SuppressWarnings("unchecked")
    public static <R, T extends R> Supplier<T> register(Registry<R> registry, String name, Supplier<T> factory) {
        DeferredRegister<R> register = (DeferredRegister<R>) REGISTERS.get(registry);
        if (register == null) {
            register = DeferredRegister.create(registry, KeyboardTheme.MOD_ID);
            register.register(modBus);
            REGISTERS.put(registry, register);
        }
        return register.register(name, factory);
    }

    public static <T extends BlockEntity> BlockEntityType<T> blockEntityType(
            BiFunction<BlockPos, BlockState, T> factory, Block block) {
        return BlockEntityType.Builder.<T>of(factory::apply, block).build(null);
    }

    public static <M extends AbstractContainerMenu> MenuType<M> menuType(BiFunction<Integer, Inventory, M> factory) {
        return new MenuType<M>(factory::apply, FeatureFlags.VANILLA_SET);
    }

    /** 创造栏，排在 before 这一栏后面。 */
    public static CreativeModeTab creativeTab(Component title, Supplier<ItemStack> icon,
                                              ResourceKey<CreativeModeTab> before,
                                              BiConsumer<CreativeModeTab.ItemDisplayParameters, CreativeModeTab.Output> items) {
        return CreativeModeTab.builder()
                .title(title)
                .icon(icon)
                .withTabsBefore(before)
                .displayItems(items::accept)
                .build();
    }

    public static <T extends CreativeModeTab> Supplier<T> registerTab(String name, Supplier<T> factory) {
        return register(BuiltInRegistries.CREATIVE_MODE_TAB, name, factory);
    }

    // ======================= 网络 =======================

    /** 协议版本：两端必须相同。在注册消息时设置。 */
    public static void protocolVersion(String version) {
        protocol = version;
    }

    /** S→C 消息；handler 在客户端主线程上执行（引用客户端类的代码要放在 lambda 里面）。 */
    public static <T extends CustomPacketPayload> void playToClient(CustomPacketPayload.Type<T> type,
                                                                    StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                                                                    Consumer<T> handler) {
        PAYLOADS.add(r -> r.playToClient(type, codec, (msg, ctx) -> handler.accept(msg)));
    }

    /** C→S 消息；handler 在服务端主线程上执行。 */
    public static <T extends CustomPacketPayload> void playToServer(CustomPacketPayload.Type<T> type,
                                                                    StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                                                                    BiConsumer<T, ServerPlayer> handler) {
        PAYLOADS.add(r -> r.playToServer(type, codec, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) {
                handler.accept(msg, player);
            }
        }));
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(protocol);
        for (Consumer<PayloadRegistrar> c : PAYLOADS) {
            c.accept(registrar);
        }
    }

    public static void sendToServer(CustomPacketPayload msg) {
        PacketDistributor.sendToServer(msg);
    }

    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload msg) {
        PacketDistributor.sendToPlayer(player, msg);
    }

    public static void sendToTrackingEntityAndSelf(Entity entity, CustomPacketPayload msg) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, msg);
    }

    // ======================= 服务器 =======================

    /** 当前服务器；没有时 null。 */
    public static MinecraftServer currentServer() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    /** 游戏目录（单人 = 客户端的游戏目录，专用服务器 = 服务器的运行目录）；曲库放在它下面。 */
    public static java.nio.file.Path gameDir() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
    }
}
