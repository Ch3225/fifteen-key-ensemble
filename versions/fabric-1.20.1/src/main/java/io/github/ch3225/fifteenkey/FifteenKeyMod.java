package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.handplay.HandPlayServer;
import io.github.ch3225.fifteenkey.loot.LootInjection;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.platform.Handshake;
import io.github.ch3225.fifteenkey.play.PlaybackServer;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.loot.v2.LootTableEvents;

/** 两端的入口（专用服务端只走这里，不引用任何客户端类）。顺序与 Forge 版的构造器一致。 */
public class FifteenKeyMod implements ModInitializer {
    @Override
    public void onInitialize() {
        // 两端：总谱物品、配方、服务端存储
        ScoreRegistry.register();
        // 两端：合奏音乐盒（方块、界面、接替 Music Maker 音乐盒的事件）
        MusicBoxRegistry.register();
        // 两端：合奏节拍器（方块、服务端合奏管理、手持演奏的开始关口）
        MetronomeRegistry.register();
        // 两端：网络通道与登录时的协议版本握手
        EditorNetwork.register();
        Handshake.register();
        // 两端：服务端播放管理（音乐盒用的 API）的事件
        PlaybackServer.registerEvents();
        // 两端：手持演奏
        HandPlayServer.registerEvents();
        // 两端：把自带的曲谱和乐器挂进原版的战利品表（决策 #69）。只改内置的表：数据包整张覆盖的那张不动
        LootTableEvents.MODIFY.register((resourceManager, lootManager, id, tableBuilder, source) -> {
            if (source.isBuiltin() && LootInjection.wants(id)) {
                tableBuilder.withPool(LootInjection.pool(id));
            }
        });
    }
}
