package io.github.ch3225.fifteenkey.core.edit;

import io.github.ch3225.fifteenkey.core.score.Score;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 编辑会话（可变，单线程）：持有当前乐谱、撤销/重做栈和"是否改过"。
 * 撤销历史最多 {@link #HISTORY_LIMIT} 步，超出丢最早的。
 * "改过" = 当前乐谱不是上次 {@link #markSaved()}（或开始时）的那个版本；撤销回到已保存版本即不再算改过。
 */
public final class EditSession {
    /** 撤销历史上限。 */
    public static final int HISTORY_LIMIT = 200;

    private final Deque<Score> undo = new ArrayDeque<>();
    private final Deque<Score> redo = new ArrayDeque<>();
    private Score current;
    private Score saved;
    private boolean dirty;

    /** 以 initial 开始，视为已保存。 */
    public EditSession(Score initial) {
        this.current = Objects.requireNonNull(initial, "initial");
        this.saved = initial;
    }

    /** 当前乐谱。 */
    public Score score() {
        return current;
    }

    /**
     * 执行一个编辑操作：结果与当前乐谱相等时什么都不做（不进撤销栈）；否则压入撤销栈、清空重做栈。
     * 操作抛出的异常（如 {@link EditException}）原样传出，会话不变。
     *
     * @return 是否有改动
     */
    public boolean apply(UnaryOperator<Score> op) {
        Score next = Objects.requireNonNull(op.apply(current), "op result");
        if (next.equals(current)) return false;
        undo.push(current);
        if (undo.size() > HISTORY_LIMIT) undo.removeLast();
        redo.clear();
        current = next;
        updateDirty();
        return true;
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    /** 撤销一步；没有可撤销的返回 false。 */
    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(current);
        current = undo.pop();
        updateDirty();
        return true;
    }

    /** 重做一步；没有可重做的返回 false。 */
    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(current);
        if (undo.size() > HISTORY_LIMIT) undo.removeLast();
        current = redo.pop();
        updateDirty();
        return true;
    }

    /** 当前乐谱是否不同于上次保存的版本。 */
    public boolean isDirty() {
        return dirty;
    }

    private void updateDirty() {
        dirty = current != saved && !current.equals(saved);
    }

    /** 记下当前乐谱为已保存版本。 */
    public void markSaved() {
        saved = current;
        dirty = false;
    }
}
