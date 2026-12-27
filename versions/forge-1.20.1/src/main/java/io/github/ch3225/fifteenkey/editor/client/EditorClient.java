package io.github.ch3225.fifteenkey.editor.client;

import io.github.ch3225.fifteenkey.core.editor.LibraryView;
import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.editor.ChunkedTransfer;
import io.github.ch3225.fifteenkey.core.editor.EditorListener;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.EditorNetwork;
import io.github.ch3225.fifteenkey.editor.ScorePayload;
import io.github.ch3225.fifteenkey.editor.ScoreSaveHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

/**
 * 编辑器的客户端入口（仅客户端；由 {@link EditorNetwork} 经 DistExecutor 在客户端主线程调用）。
 * 拼好打开消息后打开 {@link ScoreEditorScreen}；保存结果转给当前界面（实现了 {@link EditorListener} 的 Screen）。
 */
public final class EditorClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ChunkedTransfer.Receiver<EditorNetwork.OpenChunk> OPEN = new ChunkedTransfer.Receiver<>();

    /** 服务端发来的最新一份曲库状态；没开编辑器时为 {@link LibraryView#UNKNOWN}。 */
    private static LibraryView library = LibraryView.UNKNOWN;

    private EditorClient() {
    }

    public static LibraryView library() {
        return library;
    }

    /** 编辑器关掉时调用。 */
    static void clearLibrary() {
        library = LibraryView.UNKNOWN;
    }

    public static void onLibraryState(EditorNetwork.LibraryState msg) {
        library = msg.view();
    }

    public static void onOpenChunk(EditorNetwork.OpenChunk msg) {
        ChunkedTransfer.Completed<EditorNetwork.OpenChunk> done = OPEN.accept(msg, msg.chunk(), System.currentTimeMillis());
        if (done == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Score score;
        try {
            score = ScorePayload.decode(done.data());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Cannot decode the score sent by the server: {}", e.getMessage());
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.translatable(ScoreSaveHandler.MSG_BAD_DATA), true);
            }
            return;
        }
        EditorNetwork.OpenChunk head = done.meta();
        // 从曲库取出后重新打开：旧编辑器在 setScreen 里关掉时会清掉曲库状态，而新的那份已经先到了，要留住
        LibraryView latest = library;
        mc.setScreen(new ScoreEditorScreen(head.hand(), head.id(), head.version(), score));
        library = latest;
    }

    public static void onSaveResult(EditorNetwork.SaveResult msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ScoreEditorScreen editor) {
            editor.acceptSaveResult(msg);
        } else if (mc.screen instanceof EditorListener listener) {
            listener.onSaveResult(msg.ok(), msg.version(), msg.messageKey());
        } else if (mc.player != null) {
            // 界面已经关了：至少告诉玩家结果
            mc.player.displayClientMessage(Component.translatable(msg.messageKey()), true);
        }
    }
}
