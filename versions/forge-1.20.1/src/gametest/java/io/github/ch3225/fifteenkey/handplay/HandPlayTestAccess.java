package io.github.ch3225.fifteenkey.handplay;

import net.minecraft.server.level.ServerPlayer;

/**
 * 只给 GameTest 用：手持自动演奏的右键入口已经去掉（决策 #15），服务端代码先留着，测试从这里进去
 * （相当于以前被拦下的那一下右键；调用方自己保证主手是乐器、副手是总谱）。
 */
public final class HandPlayTestAccess {
    private HandPlayTestAccess() {
    }

    public static void use(ServerPlayer player) {
        HandPlayServer.onUse(player);
    }
}
