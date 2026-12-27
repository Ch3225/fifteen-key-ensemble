package io.github.ch3225.fifteenkey.musicbox.client;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;

/** 音乐盒的客户端注册（界面、琴台的动画、Music Maker 音乐盒物品的外观）。只在客户端调用。 */
public final class MusicBoxClient {
    private MusicBoxClient() {
    }

    public static void init() {
        MenuScreens.register(MusicBoxRegistry.MENU.get(), MusicBoxScreen::new);
        BlockEntityRenderers.register(MusicBoxRegistry.BLOCK_ENTITY.get(), MusicBoxRenderer::new);
        aliasOriginalItemModel();
    }

    /** Music Maker 的音乐盒物品用我们琴台的物品模型显示（决策 #40）；它放下去本来就会被接替成琴台（#4）。 */
    private static void aliasOriginalItemModel() {
        ResourceLocation theirs = MusicBoxRegistry.MUSIC_MAKER_BOX;
        ResourceLocation ours = new ResourceLocation(KeyboardTheme.MOD_ID, "item/music_box");
        ModelLoadingPlugin.register(plugin -> plugin.modifyModelOnLoad().register((model, context) ->
                context.id() instanceof ModelResourceLocation id && "inventory".equals(id.getVariant())
                        && id.getNamespace().equals(theirs.getNamespace()) && id.getPath().equals(theirs.getPath())
                        ? context.getOrLoadModel(ours) : model));
    }
}
