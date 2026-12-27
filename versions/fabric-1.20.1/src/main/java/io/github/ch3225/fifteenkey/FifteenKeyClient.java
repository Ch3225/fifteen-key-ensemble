package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.musicbox.client.MusicBoxClient;
import io.github.ch3225.fifteenkey.platform.ClientNet;
import io.github.ch3225.fifteenkey.play.client.PlaybackClientEvents;
import net.fabricmc.api.ClientModInitializer;

/** 仅客户端的入口。 */
public class FifteenKeyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // 网络接收端、协议版本握手
        ClientNet.register();
        // 乐器界面上的十五键按钮；客户端播放（定位发声）；音乐盒界面
        ClientHooks.register();
        PlaybackClientEvents.register();
        MusicBoxClient.init();
    }
}
