package io.github.ch3225.fifteenkey.editor;

import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreCodec;
import io.github.ch3225.fifteenkey.score.NbtTree;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;

/**
 * 网络上传输的乐谱字节：{@code NbtTree.toNbt(ScoreCodec.encode(score))} 的 gzip 压缩 NBT（与存档文件同一格式）。
 * 解码时用 {@link NbtAccounter} 限制解压后的大小，防止压缩炸弹。
 */
public final class ScorePayload {
    /** 解压后 NBT 的上限（NbtAccounter 的计数，约等于内存字节数）。 */
    public static final long MAX_NBT_BYTES = 64L * 1024 * 1024;

    private ScorePayload() {
    }

    /** 乐谱 → 压缩字节。编码失败抛 {@link IllegalArgumentException}。 */
    public static byte[] encode(Score score) {
        CompoundTag tag = NbtTree.toNbt(ScoreCodec.encode(score));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e); // 写内存不会发生
        }
        return out.toByteArray();
    }

    /** 压缩字节 → 乐谱。数据损坏、超限或结构不对时抛 {@link IllegalArgumentException}。 */
    public static Score decode(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new ByteArrayInputStream(bytes))))) {
            CompoundTag tag = NbtIo.read(in, NbtAccounter.create(MAX_NBT_BYTES));
            return ScoreCodec.decode(NbtTree.toTree(tag));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("bad score payload: " + e, e);
        }
    }
}
