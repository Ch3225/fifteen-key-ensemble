package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.loot.LootInjection;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxClient;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.play.client.PlaybackClientEvents;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.LootTableLoadEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(KeyboardTheme.MOD_ID)
public class FifteenKeyMod {
    public FifteenKeyMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        // 两端：总谱物品、配方、服务端存储
        ScoreRegistry.register(modBus);
        // 两端：合奏音乐盒（方块、界面、接替 Music Maker 音乐盒的事件）
        MusicBoxRegistry.register(modBus);
        // 两端：合奏节拍器（方块、服务端合奏管理、手持演奏的开始关口）
        MetronomeRegistry.register(modBus);
        // 两端：编辑器网络通道（通用初始化时注册）
        modBus.addListener(FifteenKeyMod::commonSetup);
        // 两端：服务端播放管理（音乐盒用的 API）的事件
        PlaybackServer.registerEvents();
        // 两端：手持演奏（右键拦截在两端都要做；会话只在服务端）
        HandPlayServer.registerEvents();
        // 两端：把自带的曲谱和乐器挂进原版的战利品表（决策 #69）
        MinecraftForge.EVENT_BUS.addListener(FifteenKeyMod::onLootTableLoad);
        // 仅客户端：乐器界面上的十五键按钮；客户端播放（定位发声）
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(ClientHooks.class);
            MinecraftForge.EVENT_BUS.register(PlaybackClientEvents.class);
            MusicBoxClient.init(modBus);
        }
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(EditorNetwork::register);
    }

    /** 原版的战利品表加载时挂上我们的池子（出什么、多大概率在我们自己的表里，见 {@link LootInjection}）。 */
    private static void onLootTableLoad(LootTableLoadEvent event) {
        if (LootInjection.wants(event.getName())) {
            event.getTable().addPool(LootInjection.pool(event.getName()).name(LootInjection.POOL_NAME).build());
        }
    }
}
