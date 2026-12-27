package io.github.ch3225.fifteenkey.core.edit;

import java.util.Arrays;

/**
 * 编辑请求不合法（例如删最后一个声部、音高越界）。只携带翻译键和参数，界面负责翻译显示；
 * 抛出时原乐谱不变（所有操作都是纯函数）。
 */
public final class EditException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String messageKey;
    private final Object[] args;

    /**
     * @param messageKey 翻译键，如 {@code fifteen_key_ensemble.editor.error.staff_not_empty}
     * @param args       翻译参数（可没有）
     */
    public EditException(String messageKey, Object... args) {
        super(messageKey + (args.length == 0 ? "" : " " + Arrays.toString(args)));
        this.messageKey = messageKey;
        this.args = args.clone();
    }

    /** 翻译键。 */
    public String messageKey() {
        return messageKey;
    }

    /** 翻译参数（副本）。 */
    public Object[] args() {
        return args.clone();
    }
}
