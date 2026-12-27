package io.github.ch3225.fifteenkey.core.library;

import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.KeySigMap;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreCodec;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TempoMap;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 曲库（决策 #46、#47、#48）：署名、更新、另出一版要新名字、槽数和总量上限、拿掉、重启后还在、不留半个文件。 */
class LibraryTest {
    static final Owner ANN = new Owner(UUID.fromString("00000000-0000-0000-0000-00000000000a"), "Ann");
    static final Owner BOB = new Owner(UUID.fromString("00000000-0000-0000-0000-00000000000b"), "Bob");

    /** 用 Java 序列化存编码后的总谱：和游戏里的 NBT 文件一样是“整份读、整份写”，读坏的文件会抛异常。 */
    static final class JavaFiles implements ScoreFiles {
        boolean failWrites;
        /** 这个文件夹下面的文件“暂时读不到”（不是内容坏了）。 */
        Path failReadsUnder;

        @Override
        public Score read(Path file) throws IOException {
            if (failReadsUnder != null && file.startsWith(failReadsUnder)) throw new IOException("busy: " + file);
            // 和游戏侧的约定一样：先整份读成字节（出错 = 暂时读不到），再解码（出错 = 内容坏了）
            byte[] bytes = Files.readAllBytes(file);
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) in.readObject();
                return ScoreCodec.decode(m);
            } catch (IOException | ClassNotFoundException | RuntimeException e) {
                throw new CorruptException("not a score: " + file, e);
            }
        }

        @Override
        public void write(Path file, Score score) throws IOException {
            if (failWrites) throw new IOException("disk full");
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(tmp))) {
                out.writeObject(ScoreCodec.encode(score));
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 测试建过的临时目录，进程结束时删掉（临时目录的位置由 java.io.tmpdir 定）。 */
    static final List<Path> ROOTS = new ArrayList<>();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            for (Path root : ROOTS) {
                try (var walk = Files.walk(root)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                } catch (IOException ignored) {
                    // 删不掉就留着，不影响测试结果
                }
            }
        }));
    }

    /** 一个临时目录上的曲库；时间每问一次走 1 秒，所以先后顺序是确定的。 */
    static final class Env {
        final Path root;
        final JavaFiles files = new JavaFiles();
        final List<String> log = new ArrayList<>();
        long now = 1_700_000_000_000L;
        int slots = Library.SLOTS;
        long maxBytes = Library.MAX_BYTES;
        Library lib;

        Env() {
            try {
                root = Files.createTempDirectory("fke-library");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            ROOTS.add(root);
            open();
        }

        Library open() {
            lib = new Library(root, files, () -> now += 1000, log::add, slots, maxBytes);
            return lib;
        }

        Path ownerDir(Owner o) {
            return root.resolve("players").resolve(o.name() + "_" + o.id());
        }

        Path rev(Owner o, UUID piece, int rev) {
            return ownerDir(o).resolve(piece.toString()).resolve("r" + rev + ".nbt");
        }

        UUID sign(Owner o, String title) {
            SignResult r = lib.sign(o, song(1, 8, 0), title, null);
            assertTrue(r.ok());
            return r.piece();
        }
    }

    /** parts 个声部、每个声部 notes 个四分音符；shift 让内容不一样。 */
    static Score song(int parts, int notes, int shift) {
        List<Part> ps = new ArrayList<>();
        for (int p = 0; p < parts; p++) {
            List<Event> ev = new ArrayList<>();
            for (int i = 0; i < notes; i++) ev.add(ChordEvent.of(i * 480, 480, 100, 60 + (i + p + shift) % 12));
            ps.add(new Part("P" + p, 0, StaffType.SINGLE_TREBLE, List.of(new Voice(0, ev))));
        }
        return new Score(new ScoreMeta("draft title", "", 7), TempoMap.constant(12000), TimeSigMap.COMMON,
                KeySigMap.C_MAJOR, ps);
    }

    static List<String> titles(List<Piece> list) {
        List<String> out = new ArrayList<>();
        for (Piece p : list) out.add(p.title());
        return out;
    }

    @Test
    void signingPutsThePieceInTheOwnersFolder() throws IOException {
        Env e = new Env();
        Score s = song(2, 8, 0);
        SignResult r = e.lib.sign(ANN, s, "  小星星 ", null);
        assertTrue(r.ok());
        assertEquals(1, r.rev());
        assertTrue(Files.isRegularFile(e.rev(ANN, r.piece(), 1)));
        List<Piece> list = e.lib.list(ANN);
        assertEquals(1, list.size());
        Piece p = list.get(0);
        assertTrue(p.id().equals(r.piece()));
        assertTrue(p.title().equals("小星星"));
        assertEquals(2, p.parts());
        assertEquals(1, p.rev());
        assertTrue(p.readable());
        assertEquals(0, e.lib.list(BOB).size());
        Score back = e.lib.load(r.piece());
        assertTrue(back.meta().title().equals("小星星"));
        assertEquals(1, back.meta().version());
        assertTrue(back.sameMusic(s));
        assertTrue(e.lib.isLive(ANN, r.piece()));
        assertFalse(e.lib.isLive(BOB, r.piece()));
        assertTrue(e.lib.contains(r.piece()));
        assertEquals(1, e.lib.rev(r.piece()));
        assertTrue(e.lib.locate(r.piece()).owner().equals(ANN.id()));
        assertEquals(0, e.lib.rev(UUID.randomUUID()));
        assertTrue(e.lib.load(UUID.randomUUID()) == null);
    }

    @Test
    void refusesEmptyUntitledAndOverlongTitles() {
        Env e = new Env();
        assertTrue(e.lib.sign(ANN, song(1, 0, 0), "空的", null).status() == SignResult.Status.EMPTY);
        assertTrue(e.lib.sign(ANN, song(1, 4, 0), "   ", null).status() == SignResult.Status.NO_TITLE);
        assertTrue(e.lib.sign(ANN, song(1, 4, 0), null, null).status() == SignResult.Status.NO_TITLE);
        assertTrue(e.lib.sign(ANN, song(1, 4, 0), "x".repeat(65), null).status() == SignResult.Status.FAILED);
        assertTrue(e.lib.sign(ANN, song(1, 4, 0), "x".repeat(64), null).ok());
        assertEquals(1, e.lib.list(ANN).size());
    }

    @Test
    void aNewPieceNeedsANewName() {
        Env e = new Env();
        e.sign(ANN, "Song");
        assertTrue(e.lib.sign(ANN, song(1, 8, 3), " song ", null).status() == SignResult.Status.NAME_TAKEN);
        assertEquals(1, e.lib.list(ANN).size());
        // 别人的曲库里可以有同名的
        assertTrue(e.lib.sign(BOB, song(1, 8, 3), "Song", null).ok());
        assertTrue(e.lib.sign(ANN, song(1, 8, 3), "Song 2", null).ok());
        assertEquals(2, e.lib.list(ANN).size());
        assertTrue(Library.sameTitle(" Song", "sONG "));
        assertFalse(Library.sameTitle("Song", "Song 2"));
    }

    @Test
    void updateKeepsTheSlotAndTheOldVersion() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        UUID other = e.sign(ANN, "Other");
        Score changed = song(3, 8, 5);
        SignResult r = e.lib.sign(ANN, changed, "A2", a);
        assertTrue(r.ok());
        assertTrue(r.piece().equals(a));
        assertEquals(2, r.rev());
        assertEquals(2, e.lib.list(ANN).size());
        Piece p = e.lib.piece(a);
        assertTrue(p.title().equals("A2"));
        assertEquals(2, p.rev());
        assertEquals(3, p.parts());
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 1)));
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 2)));
        assertTrue(e.lib.load(a).sameMusic(changed));
        assertEquals(2, e.lib.load(a).meta().version());
        // 更新时名字不变也可以；改成另一首的名字不行
        assertTrue(e.lib.sign(ANN, changed, "a2", a).ok());
        assertTrue(e.lib.sign(ANN, changed, "other", a).status() == SignResult.Status.NAME_TAKEN);
        assertEquals(3, e.lib.rev(a));
        // 别人的、不存在的都更新不了
        assertTrue(e.lib.sign(BOB, changed, "Mine", a).status() == SignResult.Status.GONE);
        assertTrue(e.lib.sign(ANN, changed, "Mine", UUID.randomUUID()).status() == SignResult.Status.GONE);
        assertEquals(3, e.lib.rev(a));
        assertEquals(1, e.lib.rev(other));
        assertEquals(0, e.lib.list(BOB).size());
    }

    @Test
    void slotsAreLimited() {
        Env e = new Env();
        e.slots = 3;
        e.open();
        UUID a = e.sign(ANN, "1");
        e.sign(ANN, "2");
        e.sign(ANN, "3");
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "4", null).status() == SignResult.Status.FULL);
        // 满了照样能更新；别人不受影响
        assertTrue(e.lib.sign(ANN, song(1, 8, 2), "1", a).ok());
        assertTrue(e.lib.sign(BOB, song(1, 8, 0), "4", null).ok());
        assertTrue(e.lib.remove(ANN, a));
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "4", null).ok());
        assertEquals(3, e.lib.list(ANN).size());
        assertEquals(3, e.lib.slots());
    }

    @Test
    void removedPiecesStayReadableButLeaveTheList() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        assertFalse(e.lib.remove(BOB, a));
        assertFalse(e.lib.remove(ANN, UUID.randomUUID()));
        assertTrue(e.lib.remove(ANN, a));
        assertEquals(0, e.lib.list(ANN).size());
        assertTrue(e.lib.locate(a).trashed());
        assertTrue(e.lib.load(a).meta().title().equals("A"));
        assertFalse(e.lib.isLive(ANN, a));
        assertTrue(e.lib.contains(a));
        assertFalse(Files.exists(e.rev(ANN, a, 1)));
        assertTrue(Files.isRegularFile(e.ownerDir(ANN).resolve("trash").resolve(a.toString()).resolve("r1.nbt")));
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).status() == SignResult.Status.GONE);
        assertFalse(e.lib.remove(ANN, a));
        // 名字腾出来了
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", null).ok());
    }

    @Test
    void aNewInstanceFindsEverythingOnDisk() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        UUID b = e.sign(ANN, "B");
        UUID c = e.sign(BOB, "C");
        assertTrue(e.lib.sign(ANN, song(2, 8, 4), "A", a).ok());
        assertTrue(e.lib.sign(ANN, song(2, 8, 6), "A", a).ok());
        assertTrue(e.lib.remove(ANN, b));
        List<String> before = titles(e.lib.list(ANN));
        Library fresh = e.open();
        assertTrue(titles(fresh.list(ANN)).equals(before));
        assertEquals(3, fresh.rev(a));
        assertTrue(fresh.locate(b).trashed());
        assertTrue(fresh.load(b).meta().title().equals("B"));
        assertTrue(fresh.locate(c).owner().equals(BOB.id()));
        assertTrue(fresh.isLive(BOB, c));
        assertFalse(fresh.isLive(ANN, c));
        assertTrue(fresh.load(a).sameMusic(song(2, 8, 6)));
        assertEquals(1, fresh.list(BOB).size());
        // rescan 之后也一样
        fresh.rescan();
        assertEquals(1, fresh.list(ANN).size());
        assertEquals(3, fresh.rev(a));
    }

    @Test
    void theFolderFollowsARename() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        UUID gone = e.sign(ANN, "Gone");
        assertTrue(e.lib.remove(ANN, gone));
        Owner renamed = new Owner(ANN.id(), "Annie");
        assertEquals(1, e.lib.list(renamed).size());
        assertFalse(Files.exists(e.ownerDir(ANN)));
        assertTrue(Files.isRegularFile(e.rev(renamed, a, 1)));
        assertTrue(e.lib.load(a).meta().title().equals("A"));
        assertTrue(e.lib.load(gone).meta().title().equals("Gone"));
        assertTrue(e.lib.sign(renamed, song(1, 8, 2), "A", a).ok());
        assertTrue(Files.isRegularFile(e.rev(renamed, a, 2)));
        Library fresh = e.open();
        assertEquals(2, fresh.rev(a));
        assertTrue(fresh.isLive(renamed, a));
        // 没给名字的时候不动文件夹
        assertEquals(1, fresh.list(new Owner(ANN.id(), "")).size());
        assertTrue(Files.isDirectory(e.ownerDir(renamed)));
    }

    @Test
    void oldVersionsAreTrimmed() {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        for (int i = 0; i < 8; i++) assertTrue(e.lib.sign(ANN, song(1, 8, i + 1), "A", a).ok());
        assertEquals(9, e.lib.rev(a));
        for (int r = 1; r <= 3; r++) assertFalse(Files.exists(e.rev(ANN, a, r)));
        for (int r = 4; r <= 9; r++) assertTrue(Files.isRegularFile(e.rev(ANN, a, r)));
    }

    @Test
    void overTheByteLimitTheTrashGoesFirstThenOldVersions() throws IOException {
        Env probe = new Env();
        long sz = Files.size(probe.rev(ANN, probe.sign(ANN, "A"), 1));
        Env e = new Env();
        e.maxBytes = 4 * sz;
        e.open();
        UUID a = e.sign(ANN, "A");
        UUID b = e.sign(ANN, "B");
        assertTrue(e.lib.remove(ANN, a));
        UUID c = e.sign(ANN, "C");
        UUID d = e.sign(ANN, "D");
        assertTrue(e.lib.contains(a)); // 正好 4 份：回收站里的还在
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "D", d).ok()); // 5 份 → 先清回收站
        assertFalse(e.lib.contains(a));
        assertFalse(Files.exists(e.ownerDir(ANN).resolve("trash").resolve(a.toString())));
        assertTrue(Files.isRegularFile(e.rev(ANN, d, 1)));
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "C", c).ok()); // 又是 5 份，没有回收站了 → 清最旧的旧版本（C 的第 1 版）
        assertFalse(Files.exists(e.rev(ANN, c, 1)));
        assertTrue(Files.isRegularFile(e.rev(ANN, d, 1)));
        UUID f = e.sign(ANN, "F"); // 当前版本 4 份 + D 的旧版本 → 旧版本也清掉
        assertFalse(Files.exists(e.rev(ANN, d, 1)));
        for (UUID id : List.of(b, c, d, f)) assertTrue(e.lib.load(id) != null);
        // 当前版本加起来就超了：这一首不收，什么都不留下
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "G", null).status() == SignResult.Status.TOO_BIG);
        assertEquals(4, e.lib.list(ANN).size());
        long dirs;
        try (var ds = Files.list(e.ownerDir(ANN))) {
            dirs = ds.count();
        }
        assertEquals(5, (int) dirs); // 四首 + 空的 trash
        // 别人不受这个人的占用影响
        assertTrue(e.lib.sign(BOB, song(1, 8, 0), "G", null).ok());
    }

    @Test
    void aFailedWriteLeavesNothingBehind() throws IOException {
        Env e = new Env();
        e.files.failWrites = true;
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "A", null).status() == SignResult.Status.FAILED);
        assertEquals(0, e.lib.list(ANN).size());
        try (var ds = Files.list(e.ownerDir(ANN))) {
            assertEquals(0, (int) ds.count());
        }
        e.files.failWrites = false;
        UUID a = e.sign(ANN, "A");
        Score first = e.lib.load(a);
        e.files.failWrites = true;
        assertTrue(e.lib.sign(ANN, song(1, 8, 5), "A", a).status() == SignResult.Status.FAILED);
        assertEquals(1, e.lib.rev(a));
        assertTrue(e.lib.load(a).equals(first));
        assertFalse(Files.exists(e.rev(ANN, a, 2)));
        assertFalse(e.log.isEmpty());
    }

    @Test
    void anUnreadableFileShowsAsSuch() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        UUID b = e.sign(ANN, "B");
        Files.write(e.rev(ANN, a, 1), new byte[]{1, 2, 3});
        Library fresh = e.open();
        List<Piece> list = fresh.list(ANN);
        assertEquals(2, list.size());
        Piece bad = fresh.piece(a);
        assertFalse(bad.readable());
        assertTrue(bad.title().isEmpty());
        assertTrue(fresh.piece(b).readable());
        boolean threw = false;
        try {
            fresh.load(a);
        } catch (IOException ex) {
            threw = true;
        }
        assertTrue(threw);
        // 坏掉的那首占着槽，但不挡别的名字；可以拿掉
        assertTrue(fresh.sign(ANN, song(1, 8, 0), "A", null).ok());
        assertTrue(fresh.remove(ANN, a));
        assertEquals(2, fresh.list(ANN).size());
    }

    @Test
    void aCorruptCurrentVersionFallsBackToTheLastGoodOne() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).ok());
        assertTrue(e.lib.sign(ANN, song(1, 8, 2), "A", a).ok());
        // 写第 3 版时断电：文件在，内容是半截
        Files.write(e.rev(ANN, a, 3), new byte[]{1, 2, 3});
        Library fresh = e.open();
        assertTrue(fresh.load(a).sameMusic(song(1, 8, 1)));
        assertEquals(2, fresh.rev(a));
        Piece p = fresh.piece(a);
        assertTrue(p.readable());
        assertEquals(2, p.rev());
        assertEquals(2, fresh.load(a).meta().version());
        // 坏的那份挪开留着，不删
        assertFalse(Files.exists(e.rev(ANN, a, 3)));
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 3).resolveSibling("r3.nbt.bad")));
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 1)));
        // 再更新：坏掉的那个号不再用
        SignResult r = fresh.sign(ANN, song(1, 8, 5), "A", a);
        assertTrue(r.ok());
        assertEquals(4, r.rev());
        assertTrue(fresh.load(a).sameMusic(song(1, 8, 5)));
        // 重开一次也还是这样
        Library again = e.open();
        assertEquals(4, again.rev(a));
        assertTrue(again.load(a).sameMusic(song(1, 8, 5)));
    }

    @Test
    void aTemporaryReadFailureChangesNothing() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).ok());
        Library fresh = e.open();
        e.files.failReadsUnder = e.ownerDir(ANN);
        assertFalse(fresh.piece(a).readable());
        boolean threw = false;
        try {
            fresh.load(a);
        } catch (IOException ex) {
            threw = true;
        }
        assertTrue(threw);
        // 没有退回旧版本，没有挪开任何文件
        assertEquals(2, fresh.rev(a));
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 2)));
        assertFalse(Files.exists(e.rev(ANN, a, 2).resolveSibling("r2.nbt.bad")));
        // 读得到了就恢复，不用重启
        e.files.failReadsUnder = null;
        assertTrue(fresh.piece(a).readable());
        assertTrue(fresh.piece(a).title().equals("A"));
        assertTrue(fresh.load(a).sameMusic(song(1, 8, 1)));
    }

    @Test
    void cleaningNeverTouchesAPieceItCannotRead() throws IOException {
        Env probe = new Env();
        long sz = Files.size(probe.rev(ANN, probe.sign(ANN, "A"), 1));
        Env e = new Env();
        e.maxBytes = 3 * sz;
        e.open();
        UUID a = e.sign(ANN, "A");
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).ok()); // A：两个版本
        e.sign(ANN, "B"); // 一共 3 份，正好到上限
        // A 暂时读不到的时候再出一首：占用超了，但 A 的旧版本不能动（它可能是唯一还读得出的）
        e.lib.rescan();
        e.files.failReadsUnder = e.ownerDir(ANN).resolve(a.toString());
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "C", null).ok());
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 1)));
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 2)));
        e.files.failReadsUnder = null;
        assertTrue(e.lib.load(a).sameMusic(song(1, 8, 1)));
        // 读得到以后，下一次清理才会动它的旧版本
        e.sign(BOB, "别人的不算");
        assertTrue(Files.isRegularFile(e.rev(ANN, a, 1)));
        assertTrue(e.lib.sign(ANN, song(1, 8, 3), "B2", null).status() == SignResult.Status.TOO_BIG);
    }

    @Test
    void aRejectedUpdateLeavesTheOldVersionCurrent() throws IOException {
        Env probe = new Env();
        long sz = Files.size(probe.rev(ANN, probe.sign(ANN, "A"), 1));
        Env e = new Env();
        e.maxBytes = 2 * sz;
        e.open();
        UUID a = e.sign(ANN, "A");
        e.sign(ANN, "B");
        Score first = e.lib.load(a);
        // 更新成一份大得多的：当前版本加起来超过上限
        assertTrue(e.lib.sign(ANN, song(4, 200, 1), "A", a).status() == SignResult.Status.TOO_BIG);
        assertEquals(1, e.lib.rev(a));
        assertTrue(e.lib.load(a).equals(first));
        try (var ds = Files.list(e.ownerDir(ANN).resolve(a.toString()))) {
            assertEquals(1, (int) ds.count()); // 只有 r1.nbt，没有留下 .new
        }
        Library fresh = e.open();
        assertEquals(1, fresh.rev(a));
        assertTrue(fresh.load(a).equals(first));
    }

    @Test
    void leftoversOfAnInterruptedWriteAreCleanedUp() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        Path dir = e.ownerDir(ANN).resolve(a.toString());
        Files.write(dir.resolve("r2.nbt.new"), new byte[5000]);
        Files.write(dir.resolve("r2.nbt.new.tmp"), new byte[5000]);
        Files.write(dir.resolve("r7.nbt.tmp"), new byte[10]);
        Path half = e.ownerDir(ANN).resolve(UUID.randomUUID().toString()); // 新出一首时中断：只有没写完的文件
        Files.createDirectories(half);
        Files.write(half.resolve("r1.nbt.new.tmp"), new byte[10]);
        Path keep = e.ownerDir(ANN).resolve(UUID.randomUUID().toString()); // 里面有别的东西的文件夹不删
        Files.createDirectories(keep);
        Files.writeString(keep.resolve("note.txt"), "mine");
        Library fresh = e.open();
        assertEquals(1, fresh.list(ANN).size());
        assertEquals(1, fresh.rev(a));
        try (var ds = Files.list(dir)) {
            assertEquals(1, (int) ds.count());
        }
        assertFalse(Files.exists(half));
        assertTrue(Files.isRegularFile(keep.resolve("note.txt")));
        // 没写完的第 2 版不算数：再更新得到的还是第 2 版
        SignResult r = fresh.sign(ANN, song(1, 8, 4), "A", a);
        assertTrue(r.ok());
        assertEquals(2, r.rev());
    }

    @Test
    void theSamePieceInTwoFoldersUsesTheNewerOne() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).ok());
        assertTrue(e.lib.sign(ANN, song(1, 8, 2), "A", a).ok());
        // 有人把文件夹备份了一份（只有第 1 版），名字排在正本前面
        Path backup = e.root.resolve("players").resolve("0_backup_" + ANN.id()).resolve(a.toString());
        Files.createDirectories(backup);
        Files.copy(e.rev(ANN, a, 1), backup.resolve("r1.nbt"));
        Library fresh = e.open();
        assertEquals(3, fresh.rev(a));
        assertTrue(fresh.load(a).sameMusic(song(1, 8, 2)));
        assertFalse(e.log.isEmpty());
    }

    @Test
    void twoInstancesOnOneFolderDoNotOverwriteEachOther() throws IOException {
        Env e = new Env();
        Library first = e.lib;
        UUID a = e.sign(ANN, "A");
        Library second = new Library(e.root, e.files, () -> e.now += 1000, e.log::add);
        assertTrue(second.sign(ANN, song(1, 8, 1), "A", a).ok()); // 另一个进程写了第 2 版
        SignResult r = first.sign(ANN, song(1, 8, 2), "A", a); // 这一个还以为当前是第 1 版
        assertTrue(r.ok());
        assertEquals(3, r.rev());
        Library fresh = e.open();
        assertEquals(3, fresh.rev(a));
        assertTrue(e.files.read(e.rev(ANN, a, 2)).sameMusic(song(1, 8, 1)));
        assertTrue(e.files.read(e.rev(ANN, a, 3)).sameMusic(song(1, 8, 2)));
    }

    @Test
    void titlesAreComparedTheWayPeopleSeeThem() {
        assertTrue(Library.sameTitle("e\u0301toile", "\u00e9toile")); // 同一个字的两种写法
        assertTrue(Library.sameTitle("\u200bSong\u200b", " song"));    // 零宽字符看不见
        assertTrue(Library.cleanTitle("\u200b A\tB \u200b").equals("AB"));
        Env e = new Env();
        assertTrue(e.lib.sign(ANN, song(1, 8, 0), "\u200b\u200b", null).status() == SignResult.Status.NO_TITLE);
        e.sign(ANN, "\u00e9toile");
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "E\u0301TOILE", null).status() == SignResult.Status.NAME_TAKEN);
        assertTrue(e.lib.list(ANN).get(0).title().equals("\u00e9toile"));
    }

    @Test
    void listIsNewestFirst() {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        e.sign(ANN, "B");
        e.sign(ANN, "C");
        assertTrue(titles(e.lib.list(ANN)).equals(List.of("C", "B", "A")));
        assertTrue(e.lib.sign(ANN, song(1, 8, 1), "A", a).ok());
        assertTrue(titles(e.lib.list(ANN)).equals(List.of("A", "C", "B")));
        assertTrue(titles(e.open().list(ANN)).equals(List.of("A", "C", "B")));
    }

    @Test
    void folderNamesAreSafe() {
        assertTrue(Library.safeName("Alex_01").equals("Alex_01"));
        assertTrue(Library.safeName("a b/c:d").equals("a_b_c_d"));
        assertTrue(Library.safeName("玩家一").equals("玩家一"));
        assertTrue(Library.safeName("").equals("player"));
        assertEquals(32, Library.safeName("x".repeat(50)).length());
        Env e = new Env();
        Owner odd = new Owner(UUID.fromString("00000000-0000-0000-0000-00000000000c"), "a b/c");
        UUID p = e.sign(odd, "A");
        assertTrue(Files.isDirectory(e.root.resolve("players").resolve("a_b_c_" + odd.id())));
        assertTrue(e.open().isLive(odd, p));
    }

    @Test
    void foldersThatAreNotOursAreIgnored() throws IOException {
        Env e = new Env();
        UUID a = e.sign(ANN, "A");
        Files.createDirectories(e.root.resolve("players").resolve("not-a-player"));
        Files.createDirectories(e.ownerDir(ANN).resolve("notes"));
        Files.createDirectories(e.ownerDir(ANN).resolve(UUID.randomUUID().toString())); // 没有版本文件的空文件夹
        Files.writeString(e.ownerDir(ANN).resolve(a.toString()).resolve("readme.txt"), "hi");
        Library fresh = e.open();
        assertEquals(1, fresh.list(ANN).size());
        assertEquals(1, fresh.rev(a));
    }
}
