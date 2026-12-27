package io.github.ch3225.fifteenkey.core.editor;

/** 状态栏的临时消息：翻译键 + 可选后缀，显示到某个时刻为止（时间由注入的时钟给出）。 */
final class StatusLine {
    enum Level { INFO, OK, WARN, ERROR }

    static final long INFO_NANOS = 2_500_000_000L;
    static final long ERROR_NANOS = 4_000_000_000L;

    private String key;
    private String suffix = "";
    private Level level = Level.INFO;
    private long until;
    private boolean shown;

    /** 显示一条消息：key 为翻译键（可为 null），suffix 为附加的原文。 */
    void show(Level level, String key, String suffix, long now, long durationNanos) {
        this.level = level;
        this.key = key;
        this.suffix = suffix == null ? "" : suffix;
        this.until = now + durationNanos;
        this.shown = true;
    }

    void clear() {
        shown = false;
    }

    /** 消息是否还在显示期内。 */
    boolean active(long now) {
        return shown && now - until < 0;
    }

    /** 消息的翻译键（可为 null）。 */
    String key() {
        return key;
    }

    String suffix() {
        return suffix;
    }

    Level level() {
        return level;
    }

    static int color(Level l) {
        return switch (l) {
            case INFO -> UiTheme.TEXT;
            case OK -> UiTheme.OK;
            case WARN -> UiTheme.WARN;
            case ERROR -> UiTheme.ERROR;
        };
    }
}
