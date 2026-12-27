package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.platform.FabricEvents;
import io.github.ch3225.fifteenkey.platform.Handshake;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.fabricmc.api.ModInitializer;

/** 两端的入口（专用服务端只走这里，不引用任何客户端类）。顺序与 NeoForge 版的构造器一致。 */
public class FifteenKeyMod implements ModInitializer {
    @Override
    public void onInitialize() {
        // 两端：总谱物品、配方、创造栏
        ScoreRegistry.register();
        // 两端：合奏音乐盒（方块、界面）
        MusicBoxRegistry.register();
        // 两端：合奏节拍器（方块、手持演奏的开始关口）
        MetronomeRegistry.register();
        // 两端：网络消息与登录时的协议版本握手
        EditorNetwork.register();
        Handshake.register();
        // 两端：事件
        FabricEvents.register();
    }
}
