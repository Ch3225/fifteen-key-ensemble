package io.github.ch3225.fifteenkey.editor;

import io.github.ch3225.fifteenkey.core.editor.IdTrail;
import io.github.ch3225.fifteenkey.core.library.Library;
import io.github.ch3225.fifteenkey.core.library.Piece;
import io.github.ch3225.fifteenkey.core.library.SignResult;
import io.github.ch3225.fifteenkey.core.library.Owner;
import io.github.ch3225.fifteenkey.score.ItemNbt;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreMeta;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.mm.MusicMakerInstruments;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 服务端保存编辑器发来的乐谱（只在服务端线程调用）。
 *
 * <ol>
 *   <li>玩家那只手里必须还是 fifteen_key_ensemble:score，且物品的 id 与发来的 id 相同（或都没有）；
 *       这次编辑里保存刚给它换过编号、发来的是旧编号时也算同一张（{@link IdTrail}）。</li>
 *   <li>{@code score.validate()} 不能有问题；每个声部的乐器编号都必须在 Music Maker 乐器表的范围内
 *       （0 ≤ 编号 &lt; {@link MusicMakerInstruments#count()}，乐器表还没建立时一律拒绝）。</li>
 *   <li>以同一个 id（没有则新建随机 id）、版本 = 存储里的版本 + 1（新总谱为 1）存盘。</li>
 *   <li>重写手里物品的 NBT：id、ver、title（取自乐谱）、bps 保留（新总谱为 8），
 *       parts 按新的声部顺序重建：name、ins、notes（发声音符数），
 *       与旧物品某个声部“内容相同”（旋律线与谱表类型都相等，每个旧声部最多配一次）的新声部沿用其 src / blank，
 *       改过内容或新加的声部两者都没有。改名、换乐器不算改内容。</li>
 * </ol>
 * 手里是署了名的总谱时（内容在曲库里，决策 #46～#48），第 3 条换成：改过的内容另起一个新草稿（新 id、版本 1），
 * 物品去掉署名、记下改自哪首；和曲库里那一版完全相同（没改过）时什么都不动，仍算保存成功。
 *
 * <p>署名（sign ≠ {@link #SIGN_NONE}）：检查相同，然后把内容记到玩家的曲库里，物品改写成那首的引用；
 * 署名不成时照不署名保存（改动不丢），结果仍是成功，提示换成不成的原因。</p>
 *
 * baseVersion 只用来发现并发编辑：与存储里的版本不同时记一条日志，仍然保存（后存的为准）。
 */
public final class ScoreSaveHandler {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String MSG_SAVED = "fifteen_key_ensemble.editor.saved";
    public static final String MSG_NOT_HELD = "fifteen_key_ensemble.editor.error.not_held";
    public static final String MSG_WRONG_SCORE = "fifteen_key_ensemble.editor.error.wrong_score";
    public static final String MSG_INVALID = "fifteen_key_ensemble.editor.error.invalid";
    public static final String MSG_WRITE_FAILED = "fifteen_key_ensemble.editor.error.write_failed";
    public static final String MSG_BAD_DATA = "fifteen_key_ensemble.editor.error.bad_data";
    /** 有声部的乐器编号不在 Music Maker 乐器表里（见类说明第 2 条）。 */
    public static final String MSG_BAD_INSTRUMENT = "fifteen_key_ensemble.editor.error.bad_instrument";

    public static final String MSG_SIGNED = "fifteen_key_ensemble.editor.signed";
    public static final String MSG_SIGN_UPDATED = "fifteen_key_ensemble.editor.sign.updated";
    public static final String MSG_SIGN_EMPTY = "fifteen_key_ensemble.editor.sign.error.empty";
    public static final String MSG_SIGN_NO_TITLE = "fifteen_key_ensemble.editor.sign.error.no_title";
    public static final String MSG_SIGN_NAME_TAKEN = "fifteen_key_ensemble.editor.sign.error.name_taken";
    public static final String MSG_SIGN_FULL = "fifteen_key_ensemble.editor.sign.error.full";
    public static final String MSG_SIGN_GONE = "fifteen_key_ensemble.editor.sign.error.gone";
    public static final String MSG_SIGN_TOO_BIG = "fifteen_key_ensemble.editor.sign.error.too_big";
    public static final String MSG_SIGN_FAILED = "fifteen_key_ensemble.editor.sign.error.failed";

    /** 署名标记：不署名 / 新出一首 / 更新曲库里原来那首。 */
    public static final int SIGN_NONE = 0;
    public static final int SIGN_NEW = 1;
    public static final int SIGN_UPDATE = 2;

    /** 新建总谱时物品上记的 bps（与 Music Maker 编辑器新建乐谱时相同）。 */
    public static final int NEW_SCORE_BPS = 8;

    /**
     * 保存结果。
     *
     * @param id         成功时为总谱 id（新建时是新 id）；失败时为 null
     * @param version    成功时为新版本；失败时为 −1
     * @param messageKey 提示的语言键
     */
    public record Result(boolean ok, @Nullable UUID id, int version, String messageKey) {
        static Result fail(String key) {
            return new Result(false, null, -1, key);
        }
    }

    private ScoreSaveHandler() {
    }

    /** 每个玩家这次编辑里谱子换过的编号（见 {@link IdTrail}）。只在服务端线程用。 */
    private static final IdTrail TRAIL = new IdTrail();

    /** 玩家打开了编辑器（新的一次编辑）：上一次编辑里记的旧编号作废。 */
    public static void editorOpened(ServerPlayer player) {
        TRAIL.forget(player.getUUID());
    }

    /** 不署名的保存。 */
    public static Result apply(ServerPlayer player, InteractionHand hand, @Nullable UUID id, int baseVersion, Score score) {
        return apply(player, hand, id, baseVersion, score, SIGN_NONE);
    }

    /** @param sign {@link #SIGN_NONE} / {@link #SIGN_NEW} / {@link #SIGN_UPDATE} */
    public static Result apply(ServerPlayer player, InteractionHand hand, @Nullable UUID id, int baseVersion, Score score,
                               int sign) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty() || !stack.is(ScoreRegistry.SCORE.get())) {
            return Result.fail(MSG_NOT_HELD);
        }
        CompoundTag tag = ItemNbt.get(stack);
        UUID heldId = tag != null && tag.hasUUID(ScoreItem.KEY_ID) ? tag.getUUID(ScoreItem.KEY_ID) : null;
        if (!Objects.equals(id, heldId)) {
            if (!TRAIL.sameScore(player.getUUID(), id, heldId)) {
                return Result.fail(MSG_WRONG_SCORE);
            }
            // 上一份保存 / 署名刚给这张谱子换了编号，这一份是客户端还不知道新编号时发出来的：是同一张，照新编号存
            id = heldId;
        }
        Result result = store(player, stack, tag, id, baseVersion, score, sign);
        if (result.ok() && result.id() != null) {
            TRAIL.saved(player.getUUID(), heldId, result.id());
        }
        if (result.ok()) {
            io.github.ch3225.fifteenkey.advance.Achievements.onScoreSaved(player, score,
                    MSG_SIGNED.equals(result.messageKey()) || MSG_SIGN_UPDATED.equals(result.messageKey()));
        }
        return result;
    }

    /** 检查内容并存盘（手里的物品和编号已经对上）。tag 是物品现在的数据（只读）。 */
    private static Result store(ServerPlayer player, ItemStack stack, @Nullable CompoundTag tag, @Nullable UUID id,
                                int baseVersion, Score score, int sign) {
        List<String> problems = score.validate();
        if (!problems.isEmpty()) {
            LOGGER.warn("Rejected score from {} ({} problems): {}", player.getGameProfile().getName(), problems.size(),
                    problems.subList(0, Math.min(5, problems.size())));
            return Result.fail(MSG_INVALID);
        }
        int instrumentCount = MusicMakerInstruments.count();
        for (int i = 0; i < score.parts().size(); i++) {
            int ins = score.parts().get(i).defaultInstrument();
            if (ins < 0 || ins >= instrumentCount) {
                LOGGER.warn("Rejected score from {}: part {} uses instrument {} outside 0..{}",
                        player.getGameProfile().getName(), i + 1, ins, instrumentCount - 1);
                return Result.fail(MSG_BAD_INSTRUMENT);
            }
        }

        ScoreStorage storage = ScoreStorage.get(player.getServer());
        Score stored = id == null ? null : storage.load(id);
        if (sign != SIGN_NEW && sign != SIGN_UPDATE) {
            return saveUnsigned(player, stack, id, baseVersion, score, stored);
        }

        Owner owner = LibraryHandler.owner(player);
        UUID target = sign == SIGN_UPDATE ? ScoreItem.libraryPiece(tag) : null;
        String problem;
        if (sign == SIGN_UPDATE && !storage.library().isLive(owner, target)) {
            problem = MSG_SIGN_GONE;
        } else {
            ScoreMeta meta = score.meta();
            SignResult r = storage.library().sign(owner, score, meta.title(), target);
            if (r.ok()) {
                storage.evict(r.piece());
                // 物品上的标题以曲库里存下来的为准（曲库会去掉两头空白和看不见的字符）
                Piece piece = storage.library().piece(r.piece());
                String title = piece != null && piece.readable() ? piece.title() : Library.cleanTitle(meta.title());
                Score signed = new Score(new ScoreMeta(title, meta.author(), r.rev()),
                        score.tempo(), score.timeSigs(), score.keySigs(), score.parts());
                rewriteItem(stack, r.piece(), signed, stored, owner);
                return new Result(true, r.piece(), r.rev(), target == null ? MSG_SIGNED : MSG_SIGN_UPDATED);
            }
            problem = signProblem(r.status());
        }
        // 署名没成：改动照不署名存下来，提示说明为什么没署上
        Result saved = saveUnsigned(player, stack, id, baseVersion, score, stored);
        return saved.ok() ? new Result(true, saved.id(), saved.version(), problem) : saved;
    }

    private static String signProblem(SignResult.Status status) {
        return switch (status) {
            case EMPTY -> MSG_SIGN_EMPTY;
            case NO_TITLE -> MSG_SIGN_NO_TITLE;
            case NAME_TAKEN -> MSG_SIGN_NAME_TAKEN;
            case FULL -> MSG_SIGN_FULL;
            case GONE -> MSG_SIGN_GONE;
            case TOO_BIG -> MSG_SIGN_TOO_BIG;
            default -> MSG_SIGN_FAILED;
        };
    }

    /** 不署名的保存（检查都过了之后）：内容写进世界里的草稿，重写手里的物品。stored 为保存前这个 id 的内容。 */
    private static Result saveUnsigned(ServerPlayer player, ItemStack stack, @Nullable UUID id, int baseVersion,
                                       Score score, @Nullable Score stored) {
        ScoreStorage storage = ScoreStorage.get(player.getServer());
        CompoundTag tag = ItemNbt.get(stack);
        boolean signed = ScoreItem.isSigned(tag);
        if (signed && stored != null && sameContent(stored, score)) {
            // 署了名的没改过（例如直接按 Ctrl+S）：没有要存的，署名留着
            return new Result(true, id, stored.meta().version(), MSG_SAVED);
        }
        boolean fresh = id == null || signed; // 署了名的不能改曲库里那首：改动另起一个草稿
        int prevVersion;
        if (stored != null) {
            prevVersion = stored.meta().version();
        } else {
            prevVersion = tag != null ? tag.getInt(ScoreItem.KEY_VER) : 0;
        }
        if (!fresh && baseVersion != prevVersion) {
            LOGGER.info("Score {} saved by {} from version {} while the stored version is {}; overwriting",
                    id, player.getGameProfile().getName(), baseVersion, prevVersion);
        }
        int version = fresh ? 1 : prevVersion + 1;
        UUID saveId = fresh ? UUID.randomUUID() : id;
        ScoreMeta meta = score.meta();
        Score toSave = new Score(new ScoreMeta(meta.title(), meta.author(), version),
                score.tempo(), score.timeSigs(), score.keySigs(), score.parts());
        if (!storage.save(saveId, toSave)) {
            return Result.fail(MSG_WRITE_FAILED);
        }
        rewriteItem(stack, saveId, toSave, stored, null);
        return new Result(true, saveId, version, MSG_SAVED);
    }

    /** 除了版本号，两份谱子是不是完全一样。 */
    private static boolean sameContent(Score a, Score b) {
        // 标题按曲库存的样子比：曲库里那份的标题清理过，客户端发来的没有
        return Library.cleanTitle(a.meta().title()).equals(Library.cleanTitle(b.meta().title()))
                && a.meta().author().equals(b.meta().author())
                && a.tempo().equals(b.tempo()) && a.timeSigs().equals(b.timeSigs()) && a.keySigs().equals(b.keySigs())
                && a.parts().equals(b.parts());
    }

    /**
     * 按保存后的乐谱重写物品 NBT（见类说明第 4 条）。stored 为保存前存储里的乐谱（没有时为 null）。
     * signer 不为 null 时物品成为曲库里那首的引用（加署名）；为 null 时是没署名的草稿（原来署了名的记下改自哪首）。
     */
    private static void rewriteItem(ItemStack stack, UUID id, Score saved, @Nullable Score stored, @Nullable Owner signer) {
        CompoundTag tag = ItemNbt.get(stack); // 副本：最后写回
        if (tag == null) {
            tag = new CompoundTag();
        }
        ListTag oldParts = ScoreItem.parts(tag);
        // 旧物品声部 i 对应存储里的声部 i；数目对不上时无法判断哪些没改，全部当作改过
        boolean comparable = stored != null && stored.parts().size() == oldParts.size();
        boolean[] used = new boolean[oldParts.size()];
        ListTag parts = new ListTag();
        for (Part p : saved.parts()) {
            CompoundTag pt = new CompoundTag();
            pt.putString(ScoreItem.PART_NAME, p.name());
            pt.putInt(ScoreItem.PART_INS, p.defaultInstrument());
            pt.putInt(ScoreItem.PART_NOTES, ScoreTimeline.soundingNotes(p, saved.tempo()).size());
            if (comparable) {
                for (int i = 0; i < oldParts.size(); i++) {
                    Part old = stored.parts().get(i);
                    if (!used[i] && old.staffType() == p.staffType() && old.voices().equals(p.voices())) {
                        used[i] = true;
                        CompoundTag op = oldParts.getCompound(i);
                        if (op.contains(ScoreItem.PART_SRC, Tag.TAG_COMPOUND)) {
                            pt.put(ScoreItem.PART_SRC, op.getCompound(ScoreItem.PART_SRC).copy());
                        }
                        if (ScoreItem.isBlankPart(op)) {
                            pt.putByte(ScoreItem.PART_BLANK, (byte) 1);
                        }
                        break;
                    }
                }
            }
            parts.add(pt);
        }
        if (!tag.contains(ScoreItem.KEY_BPS, Tag.TAG_ANY_NUMERIC)) {
            tag.putInt(ScoreItem.KEY_BPS, NEW_SCORE_BPS);
        }
        if (signer != null) {
            ScoreItem.putSignature(tag, signer);
        } else {
            ScoreItem.removeSignature(tag); // 要在换掉 id 之前
        }
        tag.putUUID(ScoreItem.KEY_ID, id);
        tag.putInt(ScoreItem.KEY_VER, saved.meta().version());
        tag.putString(ScoreItem.KEY_TITLE, saved.meta().title());
        tag.put(ScoreItem.KEY_PARTS, parts);
        ItemNbt.set(stack, tag);
    }
}
