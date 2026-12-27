package io.github.ch3225.fifteenkey.core.score;

/**
 * 预置乐谱文件格式错误。消息形如 {@code twinkle.json:23: part 2 bar 5: ...}（文件名 + 行号 + 说明）；行号为 0 时省略。
 */
public final class PresetFormatException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    private final String source;
    private final int line;

    public PresetFormatException(String source, int line, String message) {
        super(source + (line > 0 ? ":" + line : "") + ": " + message);
        this.source = source;
        this.line = line;
    }

    /** 出错的文件名（或资源名）。 */
    public String source() {
        return source;
    }

    /** 出错的行号（从 1 起；未知为 0）。 */
    public int line() {
        return line;
    }
}
