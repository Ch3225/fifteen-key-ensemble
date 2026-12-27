package io.github.ch3225.fifteenkey.musicbox.client;

import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** 音乐盒的客户端注册（界面、琴台的动画、Music Maker 音乐盒物品的外观）。只在客户端调用。 */
public final class MusicBoxClient {
    private MusicBoxClient() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(MusicBoxClient::clientSetup);
        modBus.addListener(MusicBoxClient::registerRenderers);
        modBus.addListener(MusicBoxClient::aliasOriginalItemModel);
    }

    /** Music Maker 的音乐盒物品用我们琴台的物品模型显示（决策 #40）；它放下去本来就会被接替成琴台（#4）。 */
    private static void aliasOriginalItemModel(ModelEvent.ModifyBakingResult event) {
        BakedModel ours = event.getModels().get(new ModelResourceLocation(MusicBoxRegistry.ITEM.getId(), "inventory"));
        if (ours != null) {
            event.getModels().put(new ModelResourceLocation(MusicBoxRegistry.MUSIC_MAKER_BOX, "inventory"), ours);
        }
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(MusicBoxRegistry.BLOCK_ENTITY.get(), MusicBoxRenderer::new);
    }

    private static void clientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(MusicBoxRegistry.MENU.get(), MusicBoxScreen::new));
    }
}
