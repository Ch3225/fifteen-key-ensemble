package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.metronome.MetronomeRegistry;
import io.github.ch3225.fifteenkey.musicbox.MusicBoxRegistry;
import io.github.ch3225.fifteenkey.platform.NeoClientEvents;
import io.github.ch3225.fifteenkey.platform.NeoEvents;
import io.github.ch3225.fifteenkey.platform.Platform;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

@Mod(KeyboardTheme.MOD_ID)
public class FifteenKeyMod {
    public FifteenKeyMod(IEventBus modBus) {
        Platform.init(modBus);
        // 两端：总谱物品、配方、创造栏
        ScoreRegistry.register();
        // 两端：合奏音乐盒（方块、界面）
        MusicBoxRegistry.register();
        // 两端：合奏节拍器（方块、手持演奏的开始关口）
        MetronomeRegistry.register();
        // 两端：网络消息
        EditorNetwork.register();
        // 两端：事件
        NeoEvents.register(modBus);
        // 仅客户端：界面注册、十五键按钮、客户端播放（专用服务器不会走进这里，也就不加载客户端类）
        if (FMLEnvironment.dist == Dist.CLIENT) {
            NeoClientEvents.register(modBus);
        }
    }
}
