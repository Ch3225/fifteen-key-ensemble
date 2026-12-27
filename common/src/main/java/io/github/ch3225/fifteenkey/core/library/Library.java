package io.github.ch3225.fifteenkey.core.library;

import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 曲库：每个玩家署过名的曲子（决策 #46、#47、#48）。放在游戏目录下、世界之上，只在服务端用。
 *
 * <pre>
 * &lt;根&gt;/players/&lt;角色名&gt;_&lt;玩家 UUID&gt;/
 *     &lt;曲子编号&gt;/r1.nbt r2.nbt …     一首一个文件夹；号最大的是当前版本，其余是留着的旧版本
 *     trash/&lt;曲子编号&gt;/…             从曲库里拿掉的；已经取出去的总谱还能读，直到被清理
 * </pre>
 *
 * <p>没有索引文件：标题、声部数都从当前版本的谱子里读，版本文件只增加、不改写，所以不会出现“索引和文件对不上”。
 * 认人只看文件夹名末尾的 UUID；角色名改了，文件夹的名字部分跟着改。
 *
 * <p>不丢数据的几条规矩：
 * <ul>
 *   <li>新版本先写成 {@code rN.nbt.new}，量过大小再改名成 {@code rN.nbt}；改名不覆盖已有的文件。
 *       没收成的版本只会留下 {@code .new}（下次扫描时清掉），不会变成当前版本。</li>
 *   <li>当前版本的内容坏了（{@link ScoreFiles.CorruptException}，比如写到一半断电）：退回最近一个读得出的旧版本，
 *       坏的改名成 {@code rN.nbt.bad} 留着，它的版本号不再用。只是暂时读不到（别的 IOException）时什么都不动。</li>
 *   <li>自动清理只动回收站和“读得出当前版本”的曲子的旧版本；各首的当前版本从不自动清，别的玩家的文件从不碰。</li>
 * </ul>
 *
 * <p>上限：每人 {@link #SLOTS} 首；每人总占用 {@link #MAX_BYTES}。每首留最近 {@link #KEEP_OLD_REVS} 个旧版本，
 * 回收站最多 {@link #MAX_TRASH} 首；占用超了先清最旧的回收站，再清最旧的旧版本。
 *
 * <p>所有方法都加了锁；游戏里只在服务端主线程调用。同一个游戏目录不要同时被两个服务端进程使用。
 */
public final class Library {
    /** 每人最多几首。 */
    public static final int SLOTS = 20;
    /** 每人的文件夹最多占多少字节（当前版本、旧版本、回收站都算）。 */
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    /** 每首留几个旧版本。 */
    public static final int KEEP_OLD_REVS = 5;
    /** 每人的回收站最多几首。 */
    public static final int MAX_TRASH = 100;
    /** 标题最长几个字符（和编辑器输入框的上限一样）。 */
    public static final int MAX_TITLE = 64;

    static final String PLAYERS = "players";
    static final String TRASH = "trash";
    /** 版本号最大到多少（文件名里最多 9 位数字）。 */
    static final int MAX_REV = 999_999_999;
    private static final Pattern REV_FILE = Pattern.compile("r([1-9]\\d{0,8})\\.nbt");
    /** 内容坏了、被挪开的版本。 */
    private static final Pattern BAD_FILE = Pattern.compile("r([1-9]\\d{0,8})\\.nbt\\.bad");
    /** 没写完就中断留下的文件（{@code .new} 和游戏侧写文件时用的 {@code .tmp}）：扫描时清掉。 */
    private static final Pattern UNFINISHED_FILE = Pattern.compile("r\\d+\\.nbt\\.(new|new\\.tmp|tmp)");

    /** 一首曲子在哪（现有的或回收站里的）。 */
    public record Located(Path file, UUID owner, int rev, boolean trashed) {
    }

    private static final class Slot {
        final UUID piece;
        final UUID owner;
        Path dir;
        boolean trashed;
        /** 当前版本号：文件夹里号最大的、没被认定坏掉的版本。 */
        int rev;

        Slot(UUID piece, UUID owner, Path dir, boolean trashed, int rev) {
            this.piece = piece;
            this.owner = owner;
            this.dir = dir;
            this.trashed = trashed;
            this.rev = rev;
        }
    }

    private final Path players;
    private final ScoreFiles files;
    private final LongSupplier clockMillis;
    private final Consumer<String> log;
    private final int slots;
    private final long maxBytes;

    /** 曲子编号 → 它在哪（所有玩家，连回收站）。第一次用到时扫一遍目录，之后随操作更新；扫描出错时不记，下次重扫。 */
    private Map<UUID, Slot> index;
    private final Map<UUID, Path> ownerDirs = new HashMap<>();
    /** 读得出的曲子的标题等（按版本号核对）；读不出的不记，下次再试。 */
    private final Map<UUID, Piece> infoCache = new HashMap<>();

    /**
     * @param root        本 mod 在游戏目录下的文件夹（{@code <游戏目录>/fifteen_key_ensemble}）；不存在时到第一次署名才建
     * @param files       读写总谱文件
     * @param clockMillis 现在的时间（毫秒）
     * @param log         出了不影响结果的问题时记一句（可以为 null）
     */
    public Library(Path root, ScoreFiles files, LongSupplier clockMillis, Consumer<String> log) {
        this(root, files, clockMillis, log, SLOTS, MAX_BYTES);
    }

    /** 测试用：自定上限。 */
    Library(Path root, ScoreFiles files, LongSupplier clockMillis, Consumer<String> log, int slots, long maxBytes) {
        this.players = Objects.requireNonNull(root, "root").resolve(PLAYERS);
        this.files = Objects.requireNonNull(files, "files");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
        this.log = log == null ? s -> {
        } : log;
        this.slots = slots;
        this.maxBytes = maxBytes;
    }

    // ================================================================== 查

    /** 这个人曲库里现有的曲子（不含回收站），最近署名的在前。目录读不了时为空列表。 */
    public synchronized List<Piece> list(Owner owner) {
        Map<UUID, Slot> idx = indexOrNull();
        if (idx == null) return List.of();
        followName(owner);
        List<Piece> out = new ArrayList<>();
        for (Slot s : List.copyOf(idx.values())) {
            if (!s.trashed && s.owner.equals(owner.id())) out.add(info(s));
        }
        out.sort(Comparator.comparingLong(Piece::signedAt).reversed().thenComparing(Piece::title)
                .thenComparing(p -> p.id().toString()));
        return out;
    }

    /** 每人最多几首。 */
    public int slots() {
        return slots;
    }

    /** 任何人的曲库里（连回收站）有没有这首。 */
    public synchronized boolean contains(UUID piece) {
        return slot(piece) != null;
    }

    /** 这首是不是这个人曲库里现有的一首（能取出、能更新）。 */
    public synchronized boolean isLive(Owner owner, UUID piece) {
        Slot s = slot(piece);
        return s != null && !s.trashed && s.owner.equals(owner.id());
    }

    /** 这首在哪；没有返回 null。 */
    public synchronized Located locate(UUID piece) {
        Slot s = slot(piece);
        return s == null ? null : new Located(revFile(s.dir, s.rev), s.owner, s.rev, s.trashed);
    }

    /** 这首的当前版本号；没有返回 0。 */
    public synchronized int rev(UUID piece) {
        Slot s = slot(piece);
        return s == null ? 0 : s.rev;
    }

    /** 这首的标题、版本号等；没有返回 null。 */
    public synchronized Piece piece(UUID piece) {
        Slot s = slot(piece);
        return s == null ? null : info(s);
    }

    /**
     * 读这首的当前版本（回收站里的也能读）。当前版本的内容坏了时退回最近一个读得出的旧版本。
     *
     * @return 没有这首时为 null
     * @throws IOException 有这首但读不出来
     */
    public synchronized Score load(UUID piece) throws IOException {
        Slot s = piece == null ? null : index().get(piece);
        return s == null ? null : read(s);
    }

    /** 丢掉内存里记的东西，下次用到时重新扫目录（有人在外面动过文件夹时用）。 */
    public synchronized void rescan() {
        index = null;
        ownerDirs.clear();
        infoCache.clear();
    }

    // ================================================================== 署名

    /**
     * 署名：把这份内容记到这个人名下。
     *
     * @param title  标题（两头的空白去掉后不能为空；同一个人的曲库里不能和另一首重名，不分大小写）
     * @param update null = 新出一首（占一个新槽）；否则是要更新的那首的编号（必须是这个人曲库里现有的）
     */
    public synchronized SignResult sign(Owner owner, Score score, String title, UUID update) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(score, "score");
        String t = cleanTitle(title);
        if (!hasNotes(score)) return SignResult.fail(SignResult.Status.EMPTY);
        if (t.isEmpty()) return SignResult.fail(SignResult.Status.NO_TITLE);
        if (t.length() > MAX_TITLE) return SignResult.fail(SignResult.Status.FAILED);
        Map<UUID, Slot> idx = indexOrNull();
        if (idx == null) return SignResult.fail(SignResult.Status.FAILED);
        Slot target = null;
        if (update != null) {
            target = idx.get(update);
            if (target == null || target.trashed || !target.owner.equals(owner.id())) {
                return SignResult.fail(SignResult.Status.GONE);
            }
        }
        int live = 0;
        long otherHeads = 0;
        String key = titleKey(t);
        for (Slot s : List.copyOf(idx.values())) {
            if (s.trashed || !s.owner.equals(owner.id())) continue;
            live++;
            if (s == target) continue;
            if (titleKey(info(s).title()).equals(key)) return SignResult.fail(SignResult.Status.NAME_TAKEN);
            otherHeads += size(revFile(s.dir, s.rev));
        }
        if (target == null && live >= slots) return SignResult.fail(SignResult.Status.FULL);

        Path ownerDir;
        try {
            ownerDir = ownerDir(owner);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot create the folder of " + owner.name() + ": " + e);
            return SignResult.fail(SignResult.Status.FAILED);
        }
        UUID piece = target != null ? target.piece : freshId(idx);
        Path pieceDir = target != null ? target.dir : ownerDir.resolve(piece.toString());
        // 版本号接在磁盘上见过的最大号后面（连坏掉挪开的也算），号码不会被用第二次
        int rev = target != null ? Math.max(target.rev, maxSeenRev(pieceDir)) + 1 : 1;
        if (rev > MAX_REV) return SignResult.fail(SignResult.Status.FAILED);
        Path file = revFile(pieceDir, rev);
        Path pending = pieceDir.resolve(file.getFileName() + ".new");
        Score stored = new Score(new ScoreMeta(t, score.meta().author(), rev), score.tempo(), score.timeSigs(),
                score.keySigs(), score.parts());
        long now = clockMillis.getAsLong();
        long bytes;
        try {
            Files.createDirectories(pieceDir);
            if (Files.exists(file)) throw new IOException(file + " already exists");
            files.write(pending, stored);
            bytes = Files.size(pending);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot write " + pending + ": " + e);
            discard(pending, pieceDir, target == null);
            return SignResult.fail(SignResult.Status.FAILED);
        }
        // 各首的当前版本加起来就超过总量上限：这一版不收
        if (otherHeads + bytes > maxBytes) {
            discard(pending, pieceDir, target == null);
            return SignResult.fail(SignResult.Status.TOO_BIG);
        }
        try {
            Files.setLastModifiedTime(pending, FileTime.fromMillis(now));
        } catch (IOException e) {
            log.accept("Library: cannot set the time of " + pending + ": " + e);
        }
        try {
            moveNoReplace(pending, file);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot rename " + pending + ": " + e);
            discard(pending, pieceDir, target == null);
            return SignResult.fail(SignResult.Status.FAILED);
        }
        // 到这里这一版已经在磁盘上了，后面出什么事都算署名成功
        if (target == null) idx.put(piece, new Slot(piece, owner.id(), pieceDir, false, rev));
        else target.rev = rev;
        infoCache.put(piece, new Piece(piece, t, rev, stored.parts().size(), now, true));
        tidy(owner.id());
        return new SignResult(SignResult.Status.OK, piece, rev);
    }

    /**
     * 从曲库里拿掉一首：挪进回收站，腾出一个槽。已经取出去的总谱还能读，直到回收站被清理。
     *
     * @return 这首不是这个人曲库里现有的，或挪不动时为 false
     */
    public synchronized boolean remove(Owner owner, UUID piece) {
        Slot s = slot(piece);
        if (s == null || s.trashed || !s.owner.equals(owner.id())) return false;
        Path trash = s.dir.getParent().resolve(TRASH);
        Path to = trash.resolve(piece.toString());
        try {
            Files.createDirectories(trash);
            Files.move(s.dir, to);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot move " + s.dir + " to the trash: " + e);
            return false;
        }
        // 挪过去了就算数；后面的事不成只记一句
        s.dir = to;
        s.trashed = true;
        try {
            // 回收站按拿掉的时间排先后
            Files.setLastModifiedTime(to, FileTime.fromMillis(clockMillis.getAsLong()));
        } catch (IOException e) {
            log.accept("Library: cannot set the time of " + to + ": " + e);
        }
        tidy(owner.id());
        return true;
    }

    /** 谱子里有没有音。 */
    public static boolean hasNotes(Score score) {
        for (Part p : score.parts()) {
            if (ScoreQuery.noteCount(p) > 0) return true;
        }
        return false;
    }

    /** 两个标题算不算重名：去掉看不见的字符和两头空白，不分大小写，同一个字的不同写法（组合字符）算同一个。 */
    public static boolean sameTitle(String a, String b) {
        return titleKey(a).equals(titleKey(b));
    }

    /** 存进曲库的标题：去掉控制字符、零宽字符这类看不见的东西，再去掉两头空白。 */
    public static String cleanTitle(String title) {
        if (title == null) return "";
        StringBuilder b = new StringBuilder(title.length());
        title.codePoints().forEach(cp -> {
            int type = Character.getType(cp);
            if (type != Character.CONTROL && type != Character.FORMAT) b.appendCodePoint(cp);
        });
        return b.toString().strip();
    }

    private static String titleKey(String title) {
        return Normalizer.normalize(cleanTitle(title), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    /** 角色名里能当文件夹名的部分：字母、数字、下划线、减号留着，别的换成下划线；最长 32 个字符。 */
    static String safeName(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length() && b.length() < 32; i++) {
            char ch = name.charAt(i);
            b.append(Character.isLetterOrDigit(ch) || ch == '_' || ch == '-' ? ch : '_');
        }
        return b.length() == 0 ? "player" : b.toString();
    }

    /** 只留 ASCII 的文件夹名（文件系统不认别的字符时用）。 */
    static String asciiName(String name) {
        StringBuilder b = new StringBuilder();
        for (char ch : safeName(name).toCharArray()) b.append(ch < 128 ? ch : '_');
        return b.toString();
    }

    // ================================================================== 目录

    private Slot slot(UUID piece) {
        Map<UUID, Slot> idx = piece == null ? null : indexOrNull();
        return idx == null ? null : idx.get(piece);
    }

    /** 索引；目录读不了时记一句、返回 null（不留下残缺的索引）。 */
    private Map<UUID, Slot> indexOrNull() {
        try {
            return index();
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot scan " + players + ": " + e);
            return null;
        }
    }

    private Map<UUID, Slot> index() throws IOException {
        if (index != null) return index;
        Map<UUID, Slot> m = new HashMap<>();
        Map<UUID, Path> dirs = new HashMap<>();
        if (Files.isDirectory(players)) {
            for (Path dir : children(players)) {
                UUID owner = ownerOf(dir);
                if (owner == null || !Files.isDirectory(dir)) continue;
                dirs.putIfAbsent(owner, dir);
                scan(m, owner, dir, false);
                Path trash = dir.resolve(TRASH);
                if (Files.isDirectory(trash)) scan(m, owner, trash, true);
            }
        }
        ownerDirs.clear();
        ownerDirs.putAll(dirs);
        infoCache.clear();
        index = m;
        return m;
    }

    private void scan(Map<UUID, Slot> m, UUID owner, Path dir, boolean trashed) throws IOException {
        for (Path p : children(dir)) {
            UUID piece = uuid(p.getFileName().toString());
            if (piece == null || !Files.isDirectory(p)) continue;
            int rev = 0;
            boolean empty = true;
            for (Path f : children(p)) {
                String n = f.getFileName().toString();
                // 上次没写完留下的：清掉
                if (UNFINISHED_FILE.matcher(n).matches() && Files.isRegularFile(f)) {
                    delete(f);
                    continue;
                }
                empty = false;
                Matcher mt = REV_FILE.matcher(n);
                if (mt.matches() && Files.isRegularFile(f)) rev = Math.max(rev, Integer.parseInt(mt.group(1)));
            }
            if (rev <= 0) {
                // 没有任何版本的空文件夹（新出一首时中断留下的）：清掉
                if (empty) delete(p);
                continue;
            }
            Slot old = m.get(piece);
            // 同一个编号出现两次（有人手动拷过文件夹）：现有的优先于回收站里的；都一样时取版本号大的
            boolean better = old == null || old.trashed && !trashed || old.trashed == trashed && rev > old.rev;
            if (old != null) log.accept("Library: piece " + piece + " exists twice: " + old.dir + " and " + p);
            if (better) m.put(piece, new Slot(piece, owner, p, trashed, rev));
        }
    }

    /** 一个文件夹里的东西；读不了（包括读到一半出错）抛 IOException。 */
    private static List<Path> children(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) out.add(p);
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        return out;
    }

    /** 文件夹名末尾的玩家 UUID（{@code <名字>_<uuid>}）；不是这种名字返回 null。 */
    private static UUID ownerOf(Path dir) {
        String n = dir.getFileName().toString();
        int cut = n.length() - 37;
        if (cut < 0 || n.charAt(cut) != '_') return null;
        return uuid(n.substring(cut + 1));
    }

    /** 标准写法的 UUID（8-4-4-4-12）；别的写法一律不认。 */
    private static UUID uuid(String s) {
        if (s.length() != 36) return null;
        try {
            UUID id = UUID.fromString(s);
            return id.toString().equalsIgnoreCase(s) ? id : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Path revFile(Path pieceDir, int rev) {
        return pieceDir.resolve("r" + rev + ".nbt");
    }

    /** 文件夹里现有的版本号（读不了目录时为空）。 */
    private List<Integer> revs(Path pieceDir) {
        List<Integer> out = new ArrayList<>();
        try {
            for (Path f : children(pieceDir)) {
                Matcher m = REV_FILE.matcher(f.getFileName().toString());
                if (m.matches() && Files.isRegularFile(f)) out.add(Integer.parseInt(m.group(1)));
            }
        } catch (IOException e) {
            log.accept("Library: cannot list " + pieceDir + ": " + e);
            out.clear();
        }
        return out;
    }

    /** 文件夹里见过的最大版本号，连坏掉挪开的也算；没有返回 0。 */
    private int maxSeenRev(Path pieceDir) {
        int max = 0;
        try {
            if (!Files.isDirectory(pieceDir)) return 0;
            for (Path f : children(pieceDir)) {
                String n = f.getFileName().toString();
                Matcher m = REV_FILE.matcher(n);
                if (!m.matches()) m = BAD_FILE.matcher(n);
                if (m.matches()) max = Math.max(max, Integer.parseInt(m.group(1)));
            }
        } catch (IOException e) {
            log.accept("Library: cannot list " + pieceDir + ": " + e);
        }
        return max;
    }

    /**
     * 读一首现在的内容。当前版本的内容坏了：退回最近一个读得出的旧版本，坏的改名成 {@code .bad} 留着。
     * 只是暂时读不到（不是 {@link ScoreFiles.CorruptException}）时原样抛出，不动任何文件。
     */
    private Score read(Slot s) throws IOException {
        try {
            return files.read(revFile(s.dir, s.rev));
        } catch (ScoreFiles.CorruptException bad) {
            log.accept("Library: " + revFile(s.dir, s.rev) + " is corrupt: " + bad);
            List<Integer> older = revs(s.dir);
            older.removeIf(r -> r >= s.rev);
            older.sort(Comparator.reverseOrder());
            for (int r : older) {
                Score sc;
                try {
                    sc = files.read(revFile(s.dir, r));
                } catch (ScoreFiles.CorruptException alsoBad) {
                    continue;
                }
                // 找到了：比它新的那些都是坏的，挪开
                for (int x : revs(s.dir)) {
                    if (x <= r) continue;
                    Path from = revFile(s.dir, x);
                    try {
                        Files.move(from, from.resolveSibling(from.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException | RuntimeException e) {
                        log.accept("Library: cannot set aside " + from + ": " + e);
                    }
                }
                log.accept("Library: piece " + s.piece + " falls back to version " + r);
                s.rev = r;
                infoCache.remove(s.piece);
                return sc;
            }
            throw bad;
        }
    }

    private Piece info(Slot s) {
        Piece cached = infoCache.get(s.piece);
        if (cached != null && cached.rev() == s.rev) return cached;
        Score sc;
        try {
            sc = read(s);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot read " + revFile(s.dir, s.rev) + ": " + e);
            // 读不出的不记：可能只是一时读不到，下次再试
            return new Piece(s.piece, "", s.rev, 0, modified(revFile(s.dir, s.rev)), false);
        }
        Piece p = new Piece(s.piece, sc.meta().title(), s.rev, sc.parts().size(), modified(revFile(s.dir, s.rev)), true);
        infoCache.put(s.piece, p);
        return p;
    }

    /** 这个人的文件夹，没有就建。角色名改了的话顺手把文件夹名改过来。 */
    private Path ownerDir(Owner owner) throws IOException {
        Path dir = followName(owner);
        if (dir != null) return dir;
        dir = dirFor(owner);
        Files.createDirectories(dir);
        ownerDirs.put(owner.id(), dir);
        return dir;
    }

    /** 这个人的文件夹应该叫什么；文件系统不认名字里的字符时只留 ASCII。 */
    private Path dirFor(Owner owner) {
        try {
            return players.resolve(safeName(owner.name()) + "_" + owner.id());
        } catch (InvalidPathException e) {
            return players.resolve(asciiName(owner.name()) + "_" + owner.id());
        }
    }

    /** 这个人已有的文件夹（没有返回 null）；名字部分和现在的角色名不一样就改名，改不动就接着用旧的。 */
    private Path followName(Owner owner) {
        Path dir = ownerDirs.get(owner.id());
        if (dir == null || owner.name().isEmpty() || index == null) return dir;
        Path to = dirFor(owner);
        if (dir.getFileName().equals(to.getFileName())) return dir;
        try {
            Files.move(dir, to);
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot rename " + dir + " to " + to + ": " + e);
            return dir;
        }
        for (Slot s : index.values()) {
            if (s.owner.equals(owner.id()) && s.dir.startsWith(dir)) s.dir = to.resolve(dir.relativize(s.dir));
        }
        ownerDirs.put(owner.id(), to);
        return to;
    }

    private static UUID freshId(Map<UUID, Slot> idx) {
        UUID id;
        do {
            id = UUID.randomUUID();
        } while (idx.containsKey(id));
        return id;
    }

    /** 改名，目标已经存在就失败（不覆盖）。 */
    private static void moveNoReplace(Path from, Path to) throws IOException {
        if (Files.exists(to)) throw new IOException(to + " already exists");
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    // ================================================================== 清理

    /** 这一版没收成：把还没改名的 {@code .new} 删掉；新的一首连它的空文件夹一起删。已有的版本文件从不在这里动。 */
    private void discard(Path pending, Path pieceDir, boolean newPiece) {
        delete(pending);
        delete(pending.resolveSibling(pending.getFileName() + ".tmp"));
        if (newPiece) {
            try {
                if (Files.isDirectory(pieceDir) && children(pieceDir).isEmpty()) Files.deleteIfExists(pieceDir);
            } catch (IOException | RuntimeException e) {
                log.accept("Library: cannot remove " + pieceDir + ": " + e);
            }
        }
    }

    /** 让这个人的文件夹回到上限以内（见类注释）。出任何问题都只记一句：清理不成不影响已经成功的操作。 */
    private void tidy(UUID owner) {
        try {
            tidyOrThrow(owner);
        } catch (RuntimeException e) {
            log.accept("Library: tidying up failed: " + e);
        }
    }

    private void tidyOrThrow(UUID owner) {
        List<Slot> mine = new ArrayList<>();
        for (Slot s : index.values()) {
            if (s.owner.equals(owner)) mine.add(s);
        }
        // 每首只留最近几个旧版本。当前版本读不出的曲子不碰：它的旧版本可能是唯一还读得出的
        List<Slot> sound = new ArrayList<>();
        for (Slot s : mine) {
            if (info(s).readable()) sound.add(s);
        }
        for (Slot s : sound) {
            List<Integer> old = revs(s.dir);
            old.removeIf(r -> r >= s.rev);
            old.sort(Comparator.reverseOrder());
            for (int i = KEEP_OLD_REVS; i < old.size(); i++) delete(revFile(s.dir, old.get(i)));
        }
        // 回收站：最旧的先清（先把时间读好再排，排的时候不再碰磁盘）
        record Aged<T>(T what, long time, String tie) {
        }
        List<Aged<Slot>> trash = new ArrayList<>();
        for (Slot s : mine) {
            if (s.trashed) trash.add(new Aged<>(s, modified(s.dir), s.piece.toString()));
        }
        trash.sort(Comparator.comparingLong((Aged<Slot> a) -> a.time()).thenComparing(Aged::tie));
        while (trash.size() > MAX_TRASH) drop(trash.remove(0).what());
        long total = 0;
        for (Slot s : mine) {
            if (index.containsKey(s.piece)) total += dirSize(s.dir);
        }
        while (total > maxBytes && !trash.isEmpty()) total -= drop(trash.remove(0).what());
        if (total <= maxBytes) return;
        // 还超：清现有曲子的旧版本，最旧的先清
        List<Aged<Path>> oldRevs = new ArrayList<>();
        for (Slot s : sound) {
            if (s.trashed || !index.containsKey(s.piece)) continue;
            for (int r : revs(s.dir)) {
                if (r < s.rev) {
                    Path f = revFile(s.dir, r);
                    oldRevs.add(new Aged<>(f, modified(f), f.toString()));
                }
            }
        }
        oldRevs.sort(Comparator.comparingLong((Aged<Path> a) -> a.time()).thenComparing(Aged::tie));
        for (Aged<Path> a : oldRevs) {
            if (total <= maxBytes) break;
            long n = size(a.what());
            if (delete(a.what())) total -= n;
        }
    }

    /**
     * 把回收站里的一首彻底删掉：旧版本先删、当前版本最后删，中途删不动就停（留下的仍然是完整的一首）。
     *
     * @return 实际腾出了多少字节
     */
    private long drop(Slot s) {
        List<Path> all;
        try {
            all = children(s.dir);
        } catch (IOException e) {
            log.accept("Library: cannot list " + s.dir + ": " + e);
            return 0;
        }
        Path head = revFile(s.dir, s.rev);
        // 版本文件按号从小到大，别的文件排最前，当前版本排最后
        all.sort(Comparator.comparingInt((Path f) -> {
            if (f.equals(head)) return Integer.MAX_VALUE;
            Matcher m = REV_FILE.matcher(f.getFileName().toString());
            return m.matches() ? Integer.parseInt(m.group(1)) : 0;
        }));
        long freed = 0;
        for (Path f : all) {
            long n = Files.isRegularFile(f) ? size(f) : 0;
            if (!delete(f)) return freed;
            freed += n;
        }
        if (!delete(s.dir)) return freed;
        index.remove(s.piece);
        infoCache.remove(s.piece);
        return freed;
    }

    /** 删一个文件或空文件夹；返回它现在是不是不在了。 */
    private boolean delete(Path p) {
        try {
            Files.deleteIfExists(p);
            return true;
        } catch (IOException | RuntimeException e) {
            log.accept("Library: cannot delete " + p + ": " + e);
            return false;
        }
    }

    private static long size(Path f) {
        try {
            return Files.size(f);
        } catch (IOException e) {
            return 0;
        }
    }

    /** 一首曲子占的地方：版本文件和坏掉挪开的文件。 */
    private long dirSize(Path dir) {
        long n = 0;
        try {
            for (Path f : children(dir)) {
                String name = f.getFileName().toString();
                if ((REV_FILE.matcher(name).matches() || BAD_FILE.matcher(name).matches()) && Files.isRegularFile(f)) {
                    n += size(f);
                }
            }
        } catch (IOException e) {
            log.accept("Library: cannot list " + dir + ": " + e);
        }
        return n;
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
