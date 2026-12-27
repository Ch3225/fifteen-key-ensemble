package io.github.ch3225.fifteenkey.core.editor;

import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.Score;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ChunkedTransferTest {
    private static byte[] random(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static ChunkedTransfer.Completed<String> feed(ChunkedTransfer.Receiver<String> r, List<ChunkedTransfer.Chunk> cs,
                                                         String meta, long now) {
        ChunkedTransfer.Completed<String> done = null;
        for (int i = 0; i < cs.size(); i++) {
            done = r.accept(meta, cs.get(i), now);
            if (i < cs.size() - 1) assertNull(done, "completed too early at chunk " + i);
        }
        return done;
    }

    @Test
    void roundTripSizes() {
        int[] sizes = {0, 1, ChunkedTransfer.MAX_CHUNK - 1, ChunkedTransfer.MAX_CHUNK, ChunkedTransfer.MAX_CHUNK + 1,
                3 * ChunkedTransfer.MAX_CHUNK + 17, ChunkedTransfer.MAX_TOTAL};
        ChunkedTransfer.Receiver<String> r = new ChunkedTransfer.Receiver<>();
        for (int n : sizes) {
            byte[] data = random(n, n);
            List<ChunkedTransfer.Chunk> cs = ChunkedTransfer.split(7, data);
            assertEquals(ChunkedTransfer.chunkCount(n), cs.size());
            for (ChunkedTransfer.Chunk c : cs) assertTrue(c.data().length <= ChunkedTransfer.MAX_CHUNK);
            ChunkedTransfer.Completed<String> done = feed(r, cs, "m" + n, 0);
            assertNotNull(done, "size " + n);
            assertEquals("m" + n, done.meta());
            assertArrayEquals(data, done.data());
            assertFalse(r.inProgress());
        }
    }

    @Test
    void tooLargeRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ChunkedTransfer.split(1, new byte[ChunkedTransfer.MAX_TOTAL + 1]));
        ChunkedTransfer.Receiver<String> r = new ChunkedTransfer.Receiver<>();
        int total = ChunkedTransfer.MAX_TOTAL + 1;
        assertNull(r.accept("x", new ChunkedTransfer.Chunk(1, 0, ChunkedTransfer.chunkCount(total), total,
                new byte[ChunkedTransfer.MAX_CHUNK]), 0));
        assertFalse(r.inProgress());
    }

    @Test
    void malformedChunksDropTransfer() {
        ChunkedTransfer.Receiver<String> r = new ChunkedTransfer.Receiver<>();
        List<ChunkedTransfer.Chunk> cs = ChunkedTransfer.split(3, random(3 * ChunkedTransfer.MAX_CHUNK, 1));
        // 跳过一片
        assertNull(r.accept("a", cs.get(0), 0));
        assertNull(r.accept("a", cs.get(2), 0));
        assertFalse(r.inProgress());
        // 没有第 0 片就来了第 1 片
        assertNull(r.accept("a", cs.get(1), 0));
        assertFalse(r.inProgress());
        // 长度与下标不符
        assertNull(r.accept("a", new ChunkedTransfer.Chunk(3, 0, 3, 3 * ChunkedTransfer.MAX_CHUNK, new byte[5]), 0));
        assertFalse(r.inProgress());
        // 分片数与总长不符
        assertNull(r.accept("a", new ChunkedTransfer.Chunk(3, 0, 1, 3 * ChunkedTransfer.MAX_CHUNK,
                new byte[ChunkedTransfer.MAX_CHUNK]), 0));
        assertFalse(r.inProgress());
        // 别的传输编号插进来
        assertNull(r.accept("a", cs.get(0), 0));
        ChunkedTransfer.Chunk c1 = cs.get(1);
        assertNull(r.accept("a", new ChunkedTransfer.Chunk(99, 1, c1.count(), c1.totalLength(), c1.data()), 0));
        assertFalse(r.inProgress());
    }

    @Test
    void newTransferReplacesOld() {
        ChunkedTransfer.Receiver<String> r = new ChunkedTransfer.Receiver<>();
        byte[] a = random(2 * ChunkedTransfer.MAX_CHUNK, 5);
        byte[] b = random(ChunkedTransfer.MAX_CHUNK + 3, 6);
        List<ChunkedTransfer.Chunk> ca = ChunkedTransfer.split(1, a);
        assertNull(r.accept("old", ca.get(0), 0));
        ChunkedTransfer.Completed<String> done = feed(r, ChunkedTransfer.split(2, b), "new", 10);
        assertNotNull(done);
        assertEquals("new", done.meta());
        assertArrayEquals(b, done.data());
        // 旧传输的剩余分片不会被接受
        assertNull(r.accept("old", ca.get(1), 20));
        assertFalse(r.inProgress());
    }

    @Test
    void staleTransferDropped() {
        ChunkedTransfer.Receiver<String> r = new ChunkedTransfer.Receiver<>();
        List<ChunkedTransfer.Chunk> cs = ChunkedTransfer.split(1, random(2 * ChunkedTransfer.MAX_CHUNK, 9));
        assertNull(r.accept("a", cs.get(0), 1000));
        assertFalse(r.dropIfStale(1000 + ChunkedTransfer.STALE_MILLIS));
        assertTrue(r.inProgress());
        assertNull(r.accept("a", cs.get(1), 1000 + ChunkedTransfer.STALE_MILLIS + 1));
        assertFalse(r.inProgress());
    }

    @Test
    void blankScoreIsValid() {
        Score s = EditorDefaults.blankScore();
        assertEquals(List.of(), s.validate());
        assertEquals(1, s.parts().size());
        assertEquals("", s.parts().get(0).name());
        assertEquals(0, s.meta().version());
        assertEquals("", s.meta().title());
    }
}
