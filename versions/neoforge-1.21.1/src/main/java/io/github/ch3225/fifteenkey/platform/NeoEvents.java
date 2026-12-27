package io.github.ch3225.fifteenkey.platform;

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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;

/** NeoForge 事件订阅（两端）：把事件转成原版类型的调用。 */
public final class NeoEvents {
    private NeoEvents() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(NeoEvents::onCreativeTab);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onServerTick);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onServerStopped);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onStartTracking);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onChunkSent);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onPlace);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onDatapackSync);
        NeoForge.EVENT_BUS.addListener(NeoEvents::onLootTableLoad);
    }

    /** 原版的战利品表加载时挂上我们的池子（决策 #69；出什么、多大概率在我们自己的表里，见 {@link LootInjection}）。 */
    private static void onLootTableLoad(LootTableLoadEvent event) {
        if (LootInjection.wants(event.getName())) {
            event.getTable().addPool(LootInjection.pool(event.getName()).name(LootInjection.POOL_NAME).build());
        }
    }

    private static void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        // 按注册名匹配 Music Maker 自己的创造栏；没装时没有这个栏，什么都不做
        if (!event.getTabKey().location().equals(ScoreRegistry.MUSIC_MAKER_TAB)) {
            return;
        }
        // Music Maker 的栏里只留空白总谱（决策 #13）；其余在我们自己的两栏里（CreativeTabs）
        ItemStack score = new ItemStack(ScoreRegistry.SCORE.get()); // 没有自定义数据 = 空白总谱
        Item sheet = MusicSheets.sheetItem();
        // 尽量放在乐谱后面；乐谱不在这个栏里（或取不到）时追加到末尾
        ItemStack anchor = sheet == null ? ItemStack.EMPTY : new ItemStack(sheet);
        if (!anchor.isEmpty() && event.getParentEntries().contains(anchor) && event.getSearchEntries().contains(anchor)) {
            event.insertAfter(anchor, score, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        } else {
            event.accept(score);
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MetronomeServer.onServerTick();
        PlaybackServer.onServerTick();
        HandPlayServer.onServerTick();
        io.github.ch3225.fifteenkey.advance.Achievements.onServerTick();
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        PresetScoreManager.onServerStopped();
        ScoreStorage.clear();
        MetronomeServer.onServerStopped();
        PlaybackServer.onServerStopped();
        HandPlayServer.onServerStopped();
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PlaybackServer.onLoggedOut(event.getEntity().getUUID());
        HandPlayServer.onLoggedOut(event.getEntity().getUUID());
        EditorNetwork.onLoggedOut(event.getEntity().getUUID());
    }

    private static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PlaybackServer.onStartTracking(player, event.getTarget());
        }
    }

    private static void onChunkSent(ChunkWatchEvent.Sent event) {
        PlaybackServer.onChunkSent(event.getPlayer(), event.getLevel(), event.getPos());
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PlaybackServer.onLevelUnload(level);
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        InteractionResult result = MusicBoxTakeover.onRightClickBlock(event.getEntity(), event.getLevel(), event.getPos());
        if (result == null) {
            result = MetronomeServer.onRightClickBlock(event.getEntity(), event.getLevel(), event.getPos(),
                    event.getHand());
        }
        if (result != null) {
            event.setCanceled(true);
            event.setCancellationResult(result);
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            MusicBoxTakeover.onPlace(level, event.getPos(), event.getPlacedBlock());
        }
    }

    private static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(PresetScoreManager.reloadListener());
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        ServerPlayer one = event.getPlayer();
        PresetScoreManager.sync(one != null ? List.of(one) : event.getPlayerList().getPlayers());
    }
}
