package io.github.ch3225.fifteenkey.core.score;

/**
 * 乐谱元数据。null 字符串按空串处理。
 *
 * @param title   标题
 * @param author  作者
 * @param version 内容版本号（每次编辑 +1，客户端缓存据此判断新旧），≥ 0
 */
public record ScoreMeta(String title, String author, int version) {
    public ScoreMeta {
        title = title == null ? "" : title;
        author = author == null ? "" : author;
    }
}
