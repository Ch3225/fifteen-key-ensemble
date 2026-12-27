package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.ClientHooks;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.follow.client.OthersNotes;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxRenderer;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxScreen;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import io.github.ch3225.fifteenkey.score.client.PresetScoreClient;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** NeoForge 的客户端事件订阅（只在客户端加载）。 */
public final class NeoClientEvents {
    private NeoClientEvents() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(NeoClientEvents::onRegisterScreens);
        modBus.addListener(NeoClientEvents::onRegisterRenderers);
        modBus.addListener(NeoClientEvents::onModifyBakingResult);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onScreenInit);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onFrame);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(NeoClientEvents::onPlaySound);
    }

    private static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(MusicBoxRegistry.MENU.get(), MusicBoxScreen::new);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(MusicBoxRegistry.BLOCK_ENTITY.get(), MusicBoxRenderer::new);
    }

    /** Music Maker 的音乐盒物品用我们琴台的物品模型显示（决策 #40）；它放下去本来就会被接替成琴台（#4）。 */
    private static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        BakedModel ours = event.getModels().get(ModelResourceLocation.inventory(
                ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "music_box")));
        if (ours != null) {
            event.getModels().put(ModelResourceLocation.inventory(MusicBoxRegistry.MUSIC_MAKER_BOX), ours);
        }
    }

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        Button button = ClientHooks.onScreenInit(event.getScreen());
        if (button != null) {
            event.addListener(button);
        }
    }

    private static void onFrame(RenderFrameEvent.Pre event) {
        PlaybackClient.update();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        PlaybackClient.update();
        PresetScoreClient.onClientTick();
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PlaybackClient.onChunkUnload(event.getChunk().getPos());
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PlaybackClient.onLevelUnload();
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PlaybackClient.onLoggingOut();
    }

    private static void onPlaySound(PlaySoundEvent event) {
        OthersNotes.onPlaySound(event.getSound());
    }
}
