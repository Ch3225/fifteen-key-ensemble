package io.github.ch3225.fifteenkey.core.editor;

/** 编辑器界面逻辑接收游戏一侧通知的接口（客户端主线程调用）。 */
public interface EditorListener {
    /**
     * 保存结果。
     *
     * @param ok         是否保存成功
     * @param version    成功时为新的内容版本；失败时为 -1
     * @param messageKey 给玩家看的提示（语言文件的键，例如 {@code fifteen_key_ensemble.editor.saved}）
     */
    void onSaveResult(boolean ok, int version, String messageKey);
}
