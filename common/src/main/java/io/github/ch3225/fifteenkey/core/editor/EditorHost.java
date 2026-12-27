package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.util.List;
import java.util.UUID;

/**
 * 编辑器界面逻辑向游戏一侧要的服务（与 Minecraft 无关的接口）：乐器列表、本地试听、保存、关闭。
 * 游戏侧由编辑器的 Screen 外壳实现（forge-1.20.1 的 {@code ScoreEditorScreen}），界面逻辑只依赖本接口。
 * 所有方法都在客户端主线程调用。
 */
public interface EditorHost {
    /**
     * 一件 Music Maker 乐器。
     *
     * @param id      乐器编号 = Music Maker {@code Items.instruments} 的下标，也就是原版乐谱 {@code prevIns}
     *                与 {@code Part.defaultInstrument} 存的值
     * @param name    显示名称（已按当前语言翻译）
     * @param minMidi 能发声的最低音（MIDI 编号，含）
     * @param maxMidi 能发声的最高音（MIDI 编号，含）
     */
    record InstrumentInfo(int id, String name, int minMidi, int maxMidi) {
    }

    /** 全部 Music Maker 乐器，按编号升序（列表下标 = 编号）。Music Maker 没准备好时为空列表。 */
    List<InstrumentInfo> instruments();

    /**
     * 本地试听：按下一个音（只有自己听得到，不发给其他玩家）。一直响到 {@link #noteOff}（或采样自然结束）。
     * 同一乐器同一音高已在响时先松开再重新起音。超出乐器音域或编号无效时什么都不做。
     *
     * @param velocity 力度 0..127
     */
    void noteOn(int instrumentId, int midi, int velocity);

    /** 松开一个音（与 Music Maker 自己的乐器界面一样淡出）；没在响时什么都不做。 */
    void noteOff(int instrumentId, int midi);

    /** 松开所有正在响的试听音。 */
    void allNotesOff();

    /** 保存（异步）：发给服务端校验并存盘，结果通过 {@link EditorListener#onSaveResult} 回来。 */
    void save(Score score);

    /** 关闭编辑器（不保存）。 */
    void close();

    /**
     * 此刻真正按着的修饰键（GLFW 修饰键位：Shift = 1，Ctrl = 2，Alt = 4）。界面在每个鼠标事件里读它
     * （外壳的鼠标事件本身不带修饰键）。外壳不知道时返回 -1，界面改用按键事件记下的状态。
     */
    default int heldModifiers() {
        return -1;
    }

    /** 此刻在玩家附近播放的合奏音乐盒，近的在前；没有、或外壳不知道时为空列表。界面每帧读它（决策 #42）。 */
    default List<NearbyPlayhead.Source> nearbyPlayback() {
        return List.of();
    }

    /** 曲库和手里这张总谱的署名情况（服务端发来的最新一份）；外壳不知道时为 {@link LibraryView#UNKNOWN}。界面每帧读它（决策 #47）。 */
    default LibraryView library() {
        return LibraryView.UNKNOWN;
    }

    /**
     * 署名（异步）：把这份内容发给服务端，保存并记到玩家名下。结果和保存一样通过 {@link EditorListener#onSaveResult} 回来，
     * 之后 {@link #library()} 会变。署名不成时，服务端照常把改动按没署名保存。
     *
     * @param update true = 更新 {@link LibraryView#update()} 那首；false = 新出一首（要一个曲库里没有的标题）
     */
    default void sign(Score score, boolean update) {
        save(score);
    }

    /**
     * 把曲库里的一首取到手里这张还没写东西的总谱上（异步）。成功时服务端会重新打开编辑器；
     * 不成时通过 {@link EditorListener#onSaveResult}（ok = false）告诉界面原因。
     */
    default void takeFromLibrary(UUID piece) {
    }

    /** 从曲库里拿掉一首（异步）；之后 {@link #library()} 会变。 */
    default void removeFromLibrary(UUID piece) {
    }
}
