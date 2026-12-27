package io.github.ch3225.fifteenkey.core.editor;

/**
 * 编辑器的三种互斥模式（决策 #9）：工具栏最左边的三段开关切换，键 V / S / N。
 * <ul>
 *   <li>{@link #VIEW} 浏览：谱面上的任何点击都不改谱；左键 = 移动播放位置并试听那里开始的音。</li>
 *   <li>{@link #SELECT} 选择：点选、Ctrl/Shift 加选、框选；对选中的音改音高、时值、删除、复制/剪切/粘贴。</li>
 *   <li>{@link #INSERT} 插入：左键放下工具栏上选好的音符或休止，从不选中；右键删除指着的音。</li>
 * </ul>
 */
enum EditorMode {
    VIEW("view", "V"),
    SELECT("select", "S"),
    INSERT("insert", "N");

    /** 翻译键的后缀（fifteen_key_ensemble.editor.ui.mode.&lt;id&gt;）。 */
    final String id;
    /** 切换键的字母（显示在提示里）。 */
    final String keyLetter;

    EditorMode(String id, String keyLetter) {
        this.id = id;
        this.keyLetter = keyLetter;
    }
}
