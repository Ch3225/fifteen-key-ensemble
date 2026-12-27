package io.github.ch3225.fifteenkey.core;

import java.util.UUID;

/**
 * 玩家身上的一张 Music Maker 乐谱（只含物品上的信息，音符数据另外向原 mod 取）。
 *
 * @param id                乐谱数据的 UUID（物品 NBT 里的 "id"）
 * @param version           数据版本（"ver"）
 * @param bps               速度：每秒多少格（"bps"，默认 8）
 * @param highlightInterval 编辑器高亮间隔（"hl"，默认 12）
 * @param title             标题（未署名时为空字符串）
 * @param offhand           是否是副手拿着的那张
 */
public record SheetRef(UUID id, int version, int bps, int highlightInterval, String title, boolean offhand) {
}
