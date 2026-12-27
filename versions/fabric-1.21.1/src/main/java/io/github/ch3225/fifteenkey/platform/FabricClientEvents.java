package io.github.ch3225.fifteenkey.platform;

import io.github.ch3225.fifteenkey.ClientHooks;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxRenderer;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxScreen;
import io.github.ch3225.fifteenkey.play.client.PlaybackClient;
import io.github.ch3225.fifteenkey.score.client.PresetScoreClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;

/**
 * Fabric 的客户端事件订阅（只在客户端加载）。渲染帧开始、客户端换世界 / 离开服务器、声音开始播放
 * 这几处由客户端 mixin 直接调用目标方法。
 */
public final class FabricClientEvents {
    private FabricClientEvents() {
    }

    public static void register() {
        MenuScreens.register(MusicBoxRegistry.MENU.get(), MusicBoxScreen::new);
        BlockEntityRenderers.register(MusicBoxRegistry.BLOCK_ENTITY.get(), MusicBoxRenderer::new);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            Button button = ClientHooks.onScreenInit(screen);
            if (button != null) {
                Screens.getButtons(screen).add(button);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            PlaybackClient.update();
            PresetScoreClient.onClientTick();
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> PlaybackClient.onChunkUnload(chunk.getPos()));
        aliasOriginalItemModel();
    }

    /** Music Maker 的音乐盒物品用我们琴台的物品模型显示（决策 #40）；它放下去本来就会被接替成琴台（#4）。 */
    private static void aliasOriginalItemModel() {
        ResourceLocation theirs = MusicBoxRegistry.MUSIC_MAKER_BOX;
        ResourceLocation theirModel = theirs.withPrefix("item/");
        ResourceLocation ours = ResourceLocation.fromNamespaceAndPath(KeyboardTheme.MOD_ID, "item/music_box");
        ModelLoadingPlugin.register(plugin -> plugin.modifyModelOnLoad().register((model, context) -> {
            ModelResourceLocation top = context.topLevelId();
            boolean theirItem = theirModel.equals(context.resourceId())
                    || top != null && "inventory".equals(top.variant()) && top.id().equals(theirs);
            return theirItem ? context.getOrLoadModel(ours) : model;
        }));
    }
}
