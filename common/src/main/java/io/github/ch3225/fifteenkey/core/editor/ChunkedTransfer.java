package io.github.ch3225.fifteenkey.core.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 大块数据（乐谱的压缩 NBT）分片传输：发送端 {@link #split} 切成不超过 {@link #MAX_CHUNK} 字节的分片，
 * 接收端用 {@link Receiver} 按顺序拼回。与 Minecraft 无关，可单独测试。
 *
 * <ul>
 *   <li>客户端 → 服务端的自定义包上限 32767 字节，所以每片最多 30000 字节，整体最多 {@link #MAX_TOTAL}（2 MB）。</li>
 *   <li>同一连接上的包按发送顺序到达，所以分片必须按 0, 1, 2… 的顺序收到；乱序或对不上的分片会丢掉正在拼的那次传输。</li>
 *   <li>每个接收端同时只拼一次传输：收到新的第 0 片时丢掉还没拼完的旧传输。</li>
 *   <li>超过 {@link #STALE_MILLIS} 没有收到新分片的未完成传输视为过期，丢掉。</li>
 * </ul>
 */
public final class ChunkedTransfer {
    /** 每片最多的字节数。 */
    public static final int MAX_CHUNK = 30000;
    /** 一次传输最多的字节数（2 MB）。 */
    public static final int MAX_TOTAL = 2 * 1024 * 1024;
    /** 一次传输最多的分片数。 */
    public static final int MAX_CHUNKS = (MAX_TOTAL + MAX_CHUNK - 1) / MAX_CHUNK;
    /** 未完成传输的过期时间（毫秒）。 */
    public static final long STALE_MILLIS = 30_000;

    private ChunkedTransfer() {
    }

    /**
     * 一个分片。
     *
     * @param transferId  传输编号（发送端自增，区分前后两次传输）
     * @param index       分片下标（0 起）
     * @param count       总分片数（≥ 1；空数据也有 1 片）
     * @param totalLength 整体字节数
     * @param data        本片数据
     */
    public record Chunk(int transferId, int index, int count, int totalLength, byte[] data) {
        public Chunk {
            Objects.requireNonNull(data, "data");
        }
    }

    /** 拼好的一次传输：第 0 片附带的头信息 + 完整数据。 */
    public record Completed<M>(M meta, byte[] data) {
    }

    /** 数据需要的分片数。 */
    public static int chunkCount(int totalLength) {
        return Math.max(1, (totalLength + MAX_CHUNK - 1) / MAX_CHUNK);
    }

    /**
     * 切片。
     *
     * @throws IllegalArgumentException 数据超过 {@link #MAX_TOTAL}
     */
    public static List<Chunk> split(int transferId, byte[] data) {
        if (data.length > MAX_TOTAL) {
            throw new IllegalArgumentException("transfer too large: " + data.length + " > " + MAX_TOTAL);
        }
        int count = chunkCount(data.length);
        List<Chunk> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int from = i * MAX_CHUNK;
            int to = Math.min(data.length, from + MAX_CHUNK);
            out.add(new Chunk(transferId, i, count, data.length, Arrays.copyOfRange(data, from, to)));
        }
        return out;
    }

    /**
     * 一个方向、一个对端的接收状态（服务端每个玩家一个，客户端一个）。不是线程安全的，请在同一线程使用。
     *
     * @param <M> 第 0 片附带的头信息类型
     */
    public static final class Receiver<M> {
        private M meta;
        private byte[] buffer;
        private int transferId;
        private int nextIndex;
        private int count;
        private int offset;
        private long lastMillis;

        /** 是否有正在拼的传输。 */
        public boolean inProgress() {
            return buffer != null;
        }

        /** 丢掉正在拼的传输。 */
        public void reset() {
            meta = null;
            buffer = null;
            nextIndex = 0;
            count = 0;
            offset = 0;
        }

        /** 正在拼的传输已过期时丢掉它；返回是否丢掉了。 */
        public boolean dropIfStale(long nowMillis) {
            if (buffer != null && nowMillis - lastMillis > STALE_MILLIS) {
                reset();
                return true;
            }
            return false;
        }

        /**
         * 收一片。
         *
         * @param meta      该片附带的头信息（只用第 0 片的）
         * @param nowMillis 当前时间（毫秒，用于过期判断）
         * @return 拼完时返回完整数据并清空状态；还没拼完或分片不合法（此时丢掉正在拼的传输）时返回 null
         */
        public Completed<M> accept(M meta, Chunk chunk, long nowMillis) {
            dropIfStale(nowMillis);
            if (!wellFormed(chunk)) {
                reset();
                return null;
            }
            if (chunk.index() == 0) {
                reset();
                this.meta = meta;
                this.buffer = new byte[chunk.totalLength()];
                this.transferId = chunk.transferId();
                this.count = chunk.count();
            } else if (buffer == null || chunk.transferId() != transferId || chunk.index() != nextIndex
                    || chunk.count() != count || chunk.totalLength() != buffer.length) {
                reset();
                return null;
            }
            System.arraycopy(chunk.data(), 0, buffer, offset, chunk.data().length);
            offset += chunk.data().length;
            nextIndex++;
            lastMillis = nowMillis;
            if (nextIndex < count) {
                return null;
            }
            Completed<M> done = new Completed<>(this.meta, buffer);
            buffer = null;
            reset();
            return done;
        }

        /** 只看分片本身：数量、长度都要与“按 MAX_CHUNK 切”的结果一致。 */
        private static boolean wellFormed(Chunk c) {
            int total = c.totalLength();
            if (total < 0 || total > MAX_TOTAL || c.count() != chunkCount(total)
                    || c.index() < 0 || c.index() >= c.count()) {
                return false;
            }
            int expected = Math.min(MAX_CHUNK, total - c.index() * MAX_CHUNK);
            return c.data().length == expected;
        }
    }
}
