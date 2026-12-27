package io.github.ch3225.fifteenkey.editor;

import io.github.ch3225.fifteenkey.core.editor.LibraryView;
import io.github.ch3225.fifteenkey.core.library.Library;
import io.github.ch3225.fifteenkey.core.library.Owner;
import io.github.ch3225.fifteenkey.core.library.Piece;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.score.ItemNbt;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 服务端：编辑器里的“曲库”（决策 #47、#48）——算出要发给客户端的曲库状态、取出、拿掉。
 * 一律按发消息的玩家自己的曲库查，别人的取不了也拿不掉。只在服务端线程调用。
 */
public final class LibraryHandler {
    public static final String MSG_NOT_BLANK = "fifteen_key_ensemble.editor.library.error.not_blank";
    public static final String MSG_UNREADABLE = "fifteen_key_ensemble.editor.library.error.unreadable";
    public static final String MSG_MISSING = "fifteen_key_ensemble.editor.library.error.missing";
    public static final String MSG_NOT_HELD = "fifteen_key_ensemble.editor.library.error.not_held";

    private LibraryHandler() {
    }

    /** 这个玩家作为曲库主人。 */
    public static Owner owner(ServerPlayer player) {
        return new Owner(player.getUUID(), player.getGameProfile().getName());
    }

    /** 玩家自己的曲库，加上这张总谱的署名情况。 */
    public static LibraryView view(ServerPlayer player, ItemStack stack) {
        Library library = ScoreStorage.get(player.getServer()).library();
        Owner owner = owner(player);
        CompoundTag tag = stack.is(ScoreRegistry.SCORE.get()) ? ItemNbt.get(stack) : null;
        UUID update = ScoreItem.libraryPiece(tag);
        String updateTitle = "";
        if (library.isLive(owner, update)) {
            updateTitle = library.piece(update).title();
        } else {
            update = null;
        }
        List<LibraryView.Entry> entries = new ArrayList<>();
        for (Piece p : library.list(owner)) {
            entries.add(new LibraryView.Entry(p.id(), p.title(), p.rev(), p.parts(), p.readable()));
        }
        return new LibraryView(true, ScoreItem.isSigned(tag), ScoreItem.signer(tag), update, updateTitle, library.slots(), entries);
    }

    /** 把曲库里的一首取到手里这张还没写东西的总谱上。成功返回 null，否则返回提示的语言键（什么都没改）。 */
    public static @Nullable String take(ServerPlayer player, InteractionHand hand, UUID piece) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty() || !stack.is(ScoreRegistry.SCORE.get())) {
            return MSG_NOT_HELD;
        }
        if (!ScoreItem.isUnwritten(stack, player.getServer())) {
            return MSG_NOT_BLANK;
        }
        ScoreStorage storage = ScoreStorage.get(player.getServer());
        Owner owner = owner(player);
        if (!storage.library().isLive(owner, piece)) {
            return MSG_MISSING;
        }
        Score score = storage.load(piece);
        if (score == null) {
            return MSG_UNREADABLE;
        }
        ScoreItem.writeReference(stack, piece, storage.library().rev(piece), score, owner);
        return null;
    }

    /** 从玩家自己的曲库里拿掉一首（挪进回收站）。成功返回 null，否则返回提示的语言键。 */
    public static @Nullable String remove(ServerPlayer player, UUID piece) {
        return ScoreStorage.get(player.getServer()).library().remove(owner(player), piece) ? null : MSG_MISSING;
    }
}
