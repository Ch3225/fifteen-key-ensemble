package io.github.ch3225.fifteenkey.core.engrave;

/**
 * 鼠标命中结果（排版坐标）。
 *
 * @param kind          HEAD = 点在符头上；STAFF = 在某行谱表的上下可及范围内；NONE = 都不是
 * @param system        行号（NONE 时为 -1）
 * @param measure       小节号（NONE 时为 -1）
 * @param staff         谱表号（NONE 时为 -1）
 * @param voiceIndex    HEAD：符头所在旋律线（{@code Part.voices} 下标）；否则 -1
 * @param eventTick     HEAD：源事件起点；否则 -1
 * @param midi          HEAD：音高；否则 -1
 * @param staffPosition HEAD：符头的谱表位置；STAFF：离鼠标最近的线/间
 * @param tick          HEAD：这一片的起点 tick；STAFF：鼠标 x 处未吸附的 tick（{@link PageLayout#tickAt}）
 */
public record Hit(Kind kind, int system, int measure, int staff, int voiceIndex, int eventTick, int midi,
                  int staffPosition, int tick) {
    public enum Kind { HEAD, STAFF, NONE }

    public static final Hit NONE = new Hit(Kind.NONE, -1, -1, -1, -1, -1, -1, 0, -1);

    /** 命中符头时的 key；否则 null。 */
    public HeadKey headKey() {
        return kind == Kind.HEAD ? new HeadKey(voiceIndex, eventTick, midi) : null;
    }
}
