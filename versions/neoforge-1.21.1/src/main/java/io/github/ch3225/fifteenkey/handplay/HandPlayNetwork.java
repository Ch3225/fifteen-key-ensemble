package io.github.ch3225.fifteenkey.handplay;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.UUID;

/**
 * 原来的手持演奏消息（7 PartList、8 PartChoice）已经删掉（协议 "8"）：选声部窗口随自动演奏的入口一起去掉了（决策 #15）。
 * 这里只剩 {@link HandPlayServer} 还在用的数据类型；等节拍器重新设计时和它一起决定去留。
 */
public final class HandPlayNetwork {
    public static final int MAX_PARTS = 256;

    private HandPlayNetwork() {
    }

    /** 声部表里的一行。 */
    public record PartRow(String name, int instrument) {
    }

    /** 等玩家选声部的那张声部表。 */
    public record PartList(UUID scoreId, int version, int heldInstrument, String title, List<PartRow> parts) {
    }

    /** 没有客户端消息了，什么都不发。 */
    static void sendPartList(ServerPlayer player, PartList msg) {
    }
}
