package io.github.ch3225.fifteenkey.core.editor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 服务端：一次编辑里，一张谱子先后用过的编号。
 *
 * <p>保存有时会给谱子换编号：新谱第一次保存（没有 → 有）、署名（草稿的编号 → 曲库里那首的编号）、
 * 改了署过名的谱子再保存（那首的编号 → 新草稿的编号）。客户端要等保存结果回来才知道新编号；
 * 结果回来之前发出的下一份（保存后马上又改了几个音，或者关掉界面时的自动保存）带的还是旧编号。
 * 服务端靠编号确认“手里还是打开编辑器时的那张谱子”，旧编号对不上就会拒绝，那点改动就丢了。</p>
 *
 * <p>所以每次保存换了编号都记在这里。发来的编号和物品现在的编号不一样时，如果物品现在的编号正是这次编辑里
 * 刚换上去的、发来的是它之前用过的，那就还是同一张谱子。玩家重新打开编辑器时清掉（{@link #forget}）。</p>
 *
 * 不是线程安全的：只在服务端线程用。
 */
public final class IdTrail {
    private static final class Trail {
        /** 物品现在的编号。 */
        UUID current;
        /** 这次编辑里它用过的编号。 */
        final Set<UUID> earlier = new HashSet<>();
        /** 这次编辑开始时它还没有编号。 */
        boolean startedWithout;
    }

    private final Map<UUID, Trail> byPlayer = new HashMap<>();

    /**
     * 一次保存成功了。
     *
     * @param before 这张谱子保存前的编号（还没有时为 null）
     * @param after  保存后的编号
     */
    public void saved(UUID player, UUID before, UUID after) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(after, "after");
        if (after.equals(before)) {
            return; // 没换编号
        }
        Trail t = byPlayer.get(player);
        if (t == null || !Objects.equals(t.current, before)) {
            t = new Trail(); // 不是接着上一次的：是另一张谱子，从头记
            byPlayer.put(player, t);
        }
        if (before == null) {
            t.startedWithout = true;
        } else {
            t.earlier.add(before);
        }
        t.earlier.remove(after); // 换回了以前用过的编号（改了署过名的谱子，再“更新”回那一首）
        t.current = after;
    }

    /**
     * 发来的编号和物品现在的编号不一样时：是不是同一张谱子在这次编辑里刚换过编号。
     * 两个编号本来就一样的情况不归这里管（调用方先比）。
     *
     * @param sent 客户端发来的编号（没有时为 null）
     * @param held 物品现在的编号（没有时为 null）
     */
    public boolean sameScore(UUID player, UUID sent, UUID held) {
        Trail t = byPlayer.get(player);
        if (t == null || held == null || !held.equals(t.current)) {
            return false;
        }
        return sent == null ? t.startedWithout : t.earlier.contains(sent);
    }

    /** 玩家重新打开了编辑器（新的一次编辑）：之前记的作废。 */
    public void forget(UUID player) {
        byPlayer.remove(player);
    }
}
