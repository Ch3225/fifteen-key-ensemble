package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.edit.EditSession;
import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.editor.EditorUi;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.client.ScoreEditorScreen;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 编辑器界面状态的自检命令 {@code editorinfo} / {@code expecteditor k=v …}（只读）。
 * 界面逻辑的字段是包内可见的，这里用反射读（只在开发客户端跑，类名、字段名不混淆）：
 * mode、sel（选中的音数）、playPos（播放位置 tick）、lastPlaced（插入模式刚放下的音 tick:midi，没有为 none）、
 * mark（谱面上是否画出“刚放下的音”的标记）、scroll（谱面滚动量，取整）、markerVisible（播放位置标记是否在谱面可见范围内）、
 * part、notes（当前声部音数）、dirty、ctrl / shift（界面此刻认为按着的修饰键）。
 */
final class EditorCommands {
    private EditorCommands() {
    }

    static Map<String, String> facts(Minecraft mc) throws Exception {
        if (!(mc.screen instanceof ScoreEditorScreen screen)) {
            throw new IllegalStateException("editor is not open");
        }
        EditorUi ui = (EditorUi) get(screen, ScoreEditorScreen.class, "ui");
        Class<?> c = ui.getClass();
        Map<String, String> m = new LinkedHashMap<>();
        m.put("mode", String.valueOf(get(ui, c, "mode")));
        m.put("sel", String.valueOf(((Collection<?>) get(ui, c, "selection")).size()));
        m.put("playPos", String.valueOf(get(ui, c, "playPos")));
        Object lp = get(ui, c, "lastPlaced");
        m.put("lastPlaced", lp == null ? "none" : call(lp, "tick") + ":" + call(lp, "midi"));
        Object paper = get(ui, c, "paper");
        m.put("mark", call(paper, "lastPlacedMark") != null ? "yes" : "no");
        m.put("scroll", String.valueOf(Math.round((Float) call(paper, "scroll"))));
        float[] g = (float[]) call(paper, "markerGeometry");
        Object rect = get(paper, paper.getClass(), "rect");
        int ry = (Integer) call(rect, "y"), rb = (Integer) call(rect, "bottom");
        m.put("markerVisible", g[1] >= ry && g[2] <= rb ? "yes" : "no");
        int part = (Integer) get(ui, c, "part");
        m.put("part", String.valueOf(part));
        EditSession session = (EditSession) get(ui, c, "session");
        Score s = session.score();
        m.put("notes", String.valueOf(ScoreQuery.noteCount(s.parts().get(part))));
        m.put("dirty", session.isDirty() ? "yes" : "no");
        Object pb = get(ui, c, "playback");
        m.put("playing", (Boolean) call(pb, "playing") ? "yes" : "no");
        m.put("paused", (Boolean) call(pb, "paused") ? "yes" : "no");
        m.put("loop", (Boolean) call(pb, "loop") ? "yes" : "no");
        m.put("pass", String.valueOf(call(pb, "pass")));
        m.put("playhead", String.valueOf(Math.round((Float) callWith(pb, "playheadTick", long.class, System.nanoTime()))));
        m.put("ctrl", (Boolean) get(ui, c, "ctrlDown") ? "yes" : "no");
        m.put("shift", (Boolean) get(ui, c, "shiftDown") ? "yes" : "no");
        return m;
    }

    /** 底栏按钮（bottom.<name>）的中心（界面坐标，与脚本的 click 同一坐标系）。 */
    static double[] buttonCenter(Minecraft mc, String name) throws Exception {
        if (!(mc.screen instanceof ScoreEditorScreen screen)) {
            throw new IllegalStateException("editor is not open");
        }
        EditorUi ui = (EditorUi) get(screen, ScoreEditorScreen.class, "ui");
        Object bottom = get(ui, ui.getClass(), "bottom");
        Object button = get(bottom, bottom.getClass(), name);
        Object rect = get(button, button.getClass(), "rect");
        return new double[]{(Integer) call(rect, "x") + (Integer) call(rect, "w") / 2.0,
                (Integer) call(rect, "y") + (Integer) call(rect, "h") / 2.0};
    }

    private static Object get(Object o, Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static Object callWith(Object o, String name, Class<?> argType, Object arg) throws ReflectiveOperationException {
        Method mt = o.getClass().getDeclaredMethod(name, argType);
        mt.setAccessible(true);
        return mt.invoke(o, arg);
    }

    private static Object call(Object o, String name) throws ReflectiveOperationException {
        Class<?> c = o.getClass();
        while (c != null) {
            try {
                Method mt = c.getDeclaredMethod(name);
                mt.setAccessible(true);
                return mt.invoke(o);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchMethodException(o.getClass().getName() + "." + name + "()");
    }
}
