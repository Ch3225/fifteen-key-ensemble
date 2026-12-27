package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.platform.ClientNet;
import io.github.ch3225.fifteenkey.platform.FabricClientEvents;
import net.fabricmc.api.ClientModInitializer;

/** 仅客户端的入口（在两端入口之后运行，消息类型此时都已登记）。 */
public class FifteenKeyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // 网络接收端、协议版本握手
        ClientNet.register();
        // 界面注册、十五键按钮、客户端播放
        FabricClientEvents.register();
    }
}
