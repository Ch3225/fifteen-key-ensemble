package io.github.ch3225.fifteenkey.core.library;

import java.util.UUID;

/**
 * 曲库里的一首（占一个槽）。
 *
 * @param id       曲子编号；署了名的总谱物品上的 id 就是它
 * @param title    标题；文件读不出来时为空串
 * @param rev      当前版本号，从 1 起，每次“更新”加 1
 * @param parts    声部数；文件读不出来时为 0
 * @param signedAt 当前版本署名的时间（毫秒）
 * @param readable 当前版本的文件读不读得出来
 */
public record Piece(UUID id, String title, int rev, int parts, long signedAt, boolean readable) {
}
