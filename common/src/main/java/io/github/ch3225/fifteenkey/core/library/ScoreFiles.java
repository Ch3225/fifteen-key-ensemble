package io.github.ch3225.fifteenkey.core.library;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.io.IOException;
import java.nio.file.Path;

/** 把一份总谱读出、写进一个文件。游戏侧用压缩 NBT 实现（和世界里的总谱文件同一种格式）。 */
public interface ScoreFiles {
    /**
     * 文件读得到、但里面的内容不是一份合法的总谱（写到一半断电、被别的程序改坏……）。
     * 曲库只在遇到它时才认定“这个版本坏了”并退回旧版本；别的 IOException 一律当成暂时读不到，不动任何文件。
     */
    final class CorruptException extends IOException {
        private static final long serialVersionUID = 1L;

        public CorruptException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 读一个文件。实现要分两步：先把整个文件读成字节（这一步出错原样抛 IOException），再解码
     * （这一步出任何错都抛 {@link CorruptException}）。不管成不成，返回时文件都必须已经关掉
     * ——Windows 上漏一个句柄，所在的文件夹就挪不动、删不掉。
     */
    Score read(Path file) throws IOException;

    /**
     * 写一个文件（上级目录已经存在）。实现要保证“要么整个写好，要么没有这个文件”：先写临时文件、
     * 把内容刷到磁盘上（{@code FileChannel.force(true)}），再改名过去。失败时抛异常，不留下半个文件。
     */
    void write(Path file, Score score) throws IOException;
}
