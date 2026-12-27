package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.loot.LootInjection;
import io.github.ch3225.fifteenkey.metronome.MetronomeServer;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxTakeover;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.MusicSheets;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Fabric 事件订阅（两端）：把事件转成原版类型的调用，对应 NeoForge 版的事件订阅类。
 * 开始跟踪实体、区块发送完、放下方块三处 Fabric API 没有时机合适的事件，由 mixin 直接调用目标方法。
 */
public final class FabricEvents {
    private FabricEvents() {
    }

    public static void register() {
        // Music Maker 的栏里只留空白总谱；其余在我们自己的两栏里（CreativeTabs）。没装时没有这个栏，事件不触发
        ItemGroupEvents.modifyEntriesEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, ScoreRegistry.MUSIC_MAKER_TAB))
                .register(entries -> {
                    ItemStack score = new ItemStack(ScoreRegistry.SCORE.get()); // 没有自定义数据 = 空白总谱
                    Item sheet = MusicSheets.sheetItem();
                    if (sheet == null) {
                        entries.accept(score);
                    } else {
                        // 放在乐谱后面；乐谱不在这个栏里时追加到末尾
                        entries.addAfter(sheet, score);
                    }
                });
        // 把自带的曲谱和乐器挂进原版的战利品表（决策 #69）。只改内置的表：数据包整张覆盖的那张不动
        LootTableEvents.MODIFY.register((key, tableBuilder, source, registries) -> {
            if (source.isBuiltin() && LootInjection.wants(key.location())) {
                tableBuilder.withPool(LootInjection.pool(key.location()));
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            MetronomeServer.onServerTick();
            PlaybackServer.onServerTick();
            HandPlayServer.onServerTick();
            io.github.ch3225.fifteenkey.advance.Achievements.onServerTick();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PresetScoreManager.onServerStopped();
            ScoreStorage.clear();
            MetronomeServer.onServerStopped();
            PlaybackServer.onServerStopped();
            HandPlayServer.onServerStopped();
        });
        // 断线事件可能在网络线程触发：切回服务端线程（已经在服务端线程时立即执行）
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.player;
            server.execute(() -> {
                PlaybackServer.onLoggedOut(player.getUUID());
                HandPlayServer.onLoggedOut(player.getUUID());
                EditorNetwork.onLoggedOut(player.getUUID());
            });
        });
        ServerWorldEvents.UNLOAD.register((server, level) -> PlaybackServer.onLevelUnload(level));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            InteractionResult result = MusicBoxTakeover.onRightClickBlock(player, level, hit.getBlockPos());
            if (result == null) {
                result = MetronomeServer.onRightClickBlock(player, level, hit.getBlockPos(), hand);
            }
            return result == null ? InteractionResult.PASS : result;
        });
        registerPresetReload();
        // 登录和 /reload 时逐个玩家调用
        ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) ->
                PresetScoreManager.sync(List.of(player)));
    }

    /** 预置总谱的数据包重载监听器（Fabric 要求带一个 id）。 */
    private static void registerPresetReload() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "preset_scores");
        PreparableReloadListener listener = PresetScoreManager.reloadListener();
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
}
