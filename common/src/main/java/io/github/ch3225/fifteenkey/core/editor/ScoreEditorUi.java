package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.EditException;
import io.github.ch3225.fifteenkey.core.edit.EditSession;
import io.github.ch3225.fifteenkey.core.edit.EventRef;
import io.github.ch3225.fifteenkey.core.edit.GroupOps;
import io.github.ch3225.fifteenkey.core.edit.NoteRef;
import io.github.ch3225.fifteenkey.core.edit.ScoreOps;
import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.edit.Triplets;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.library.Library;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.notate.StaffPitch;
import io.github.ch3225.fifteenkey.core.score.ChordEvent;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.NotePitch;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.StaffType;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import io.github.ch3225.fifteenkey.core.score.Voice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;

/**
 * 五线谱编辑器的界面逻辑（与 Minecraft 无关）：上方工具栏、左侧声部/乐谱栏、中间谱面、下方播放与保存栏。
 * 全部编辑都经 {@link EditSession}（可撤销）；发声、保存经 {@link EditorHost}。
 * 时间（试听的松开、播放、提示消息）一律取注入的时钟，便于测试。
 *
 * <p>三种互斥模式（{@link EditorMode}，决策 #9）决定谱面上鼠标与方向键的含义；左侧栏在任何模式下都能用。
 * 播放位置（{@link #playPos}）是与模式无关的一个 tick：谱面上画成带小三角的竖线，空格从这里开始播放。</p>
 *
 * <p>外壳的鼠标事件不带修饰键：每个鼠标事件前向外壳要此刻真正按着的 Ctrl/Shift（{@link EditorHost#heldModifiers}）；
 * 外壳不知道时退回按键事件记下的状态（{@link #ctrlDown}、{@link #shiftDown}）。</p>
 *
 * <p>布局在 {@link #render} 里按窗口大小与文字实际宽度计算，输入事件使用上一帧的布局。</p>
 */
public final class ScoreEditorUi implements EditorUi {
    static final int PREVIEW_VELOCITY = 100;
    static final long PREVIEW_NANOS = 300_000_000L;
    static final long SAVE_STATUS_NANOS = 30_000_000_000L;

    final EditorHost host;
    private final LongSupplier clock;
    final EditSession session;

    // ---- 模式与编辑状态
    EditorMode mode;
    int part;
    int durType = NotatedValue.QUARTER;
    boolean dotted;
    /** 三连音开关（只在插入模式下能开）：打开时放的是一组新的三连音里的音。 */
    boolean triplet;
    boolean restMode;
    Accidental armed = Accidental.NONE;
    /** 选择模式下选中的音（只属于当前声部；其它模式下为空）。 */
    final Set<NoteRef> selection = new LinkedHashSet<>();
    /** 插入模式下刚放下的音（↑↓ 调它）；下一次放音或换模式时清掉。 */
    NoteRef lastPlaced;
    /** 播放位置（tick）。 */
    int playPos;
    /** 编辑器内的剪贴板（换声部也保留；不是系统剪贴板）。 */
    GroupOps.Clip clipboard;
    boolean ctrlDown, shiftDown;

    // ---- 界面
    int width, height;
    private ScoreCanvas canvas;
    final Toolbar toolbar;
    final SidePanel side;
    final PaperView paper;
    final BottomBar bottom;
    final Playback playback = new Playback();
    private final NearbyPlayhead nearby = new NearbyPlayhead();
    /** 上一帧附近音乐盒播放线的 tick；没有时为 -1。 */
    private float nearbyLast = -1;
    final StatusLine status = new StatusLine();
    private Dropdown dropdown;
    private Button dropdownButton;
    private LibraryPopup libraryPopup;
    /** 已经请求“从曲库取”：手里这份空白内容不要了，界面关掉时不再保存。 */
    private boolean taking;
    /** 刚请求从曲库里拿掉的那首：等它真的从曲库里消失时说一声。 */
    private UUID removing;
    private TextField focused;
    private final List<long[]> previewOffs = new ArrayList<>();
    private String hoverWarning;

    // ---- 保存
    boolean savePending;
    private Score saveRequested;

    public ScoreEditorUi(Score initial, EditorHost host) {
        this(initial, host, System::nanoTime);
    }

    public ScoreEditorUi(Score initial, EditorHost host, LongSupplier nanoClock) {
        this.session = new EditSession(Objects.requireNonNull(initial, "initial"));
        this.host = Objects.requireNonNull(host, "host");
        this.clock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.mode = hasNotes(initial) ? EditorMode.VIEW : EditorMode.INSERT;
        this.toolbar = new Toolbar(this);
        this.side = new SidePanel(this);
        this.paper = new PaperView(this);
        this.bottom = new BottomBar(this);
    }

    /** 乐谱里有没有音符（打开时据此选默认模式：有音 → 浏览，没有 → 插入）。 */
    static boolean hasNotes(Score s) {
        for (Part p : s.parts()) {
            if (ScoreQuery.noteCount(p) > 0) return true;
        }
        return false;
    }

    // ================================================================== 工具

    long now() {
        return clock.getAsLong();
    }

    /** 翻译（还没有画布时原样返回键）。 */
    String tr(String key) {
        return canvas == null ? key : canvas.translate(key);
    }

    NotatedValue value() {
        return new NotatedValue(durType, dotted ? 1 : 0);
    }

    Part currentPart() {
        return session.score().parts().get(part);
    }

    EditorHost.InstrumentInfo instrumentInfo(int id) {
        List<EditorHost.InstrumentInfo> list = host.instruments();
        if (id >= 0 && id < list.size() && list.get(id).id() == id) return list.get(id);
        for (EditorHost.InstrumentInfo i : list) if (i.id() == id) return i;
        return null;
    }

    String instrumentName(int id) {
        EditorHost.InstrumentInfo i = instrumentInfo(id);
        return i != null ? i.name() : tr("fifteen_key_ensemble.editor.ui.instrument_n") + id;
    }

    Button dropdownAnchor() {
        return dropdown == null ? null : dropdownButton;
    }

    Dropdown dropdown() {
        return dropdown;
    }

    TextField focusedField() {
        return focused;
    }

    // ================================================================== 模式

    /** 切换模式：取消拖动/框选；离开选择模式时清空选中；忘掉"刚放下的音"。 */
    void setMode(EditorMode m) {
        if (m == mode) return;
        paper.cancelDrag();
        mode = m;
        if (m != EditorMode.SELECT) selection.clear();
        if (m != EditorMode.INSERT) triplet = false;
        lastPlaced = null;
    }

    /** 浏览模式下谱面不改谱，工具栏的编辑按钮不可用。 */
    boolean editingEnabled() {
        return mode != EditorMode.VIEW;
    }

    // ================================================================== 编辑

    /**
     * 撤销/重做时恢复选中：键 = 乐谱对象本身（撤销栈里的同一个对象），值 = 离开这个版本时的选中。
     * 每次改谱前记下改之前的版本的选中；撤销/重做前记下要离开的版本的选中。
     */
    private final Map<Score, List<NoteRef>> selectionMemo = new IdentityHashMap<>();

    private void rememberSelection(Score s, Collection<NoteRef> sel) {
        if (selectionMemo.size() > 4 * EditSession.HISTORY_LIMIT) selectionMemo.clear();
        selectionMemo.put(s, List.copyOf(sel));
    }

    private void rememberSelection() {
        rememberSelection(session.score(), selection);
    }

    /** 撤销/重做之后：选择模式下换回那个版本当时的选中（再由 validate 去掉找不到的）。 */
    private void restoreSelection() {
        List<NoteRef> sel = selectionMemo.get(session.score());
        if (mode == EditorMode.SELECT && sel != null) setSelection(sel);
    }

    /** 对会话做一次编辑：先停止播放；EditException 显示在状态栏（会话不变）。返回是否没有出错。 */
    boolean edit(UnaryOperator<Score> op) {
        stopPlayback();
        rememberSelection();
        try {
            session.apply(op);
        } catch (EditException e) {
            error(e.messageKey());
            return false;
        }
        validate();
        return true;
    }

    void error(String key) {
        status.show(StatusLine.Level.ERROR, key, "", now(), StatusLine.ERROR_NANOS);
    }

    void info(String key) {
        info(key, "");
    }

    void info(String key, String suffix) {
        status.show(StatusLine.Level.INFO, key, suffix, now(), StatusLine.INFO_NANOS);
    }

    /** 让选中的声部、选中的音、刚放下的音、播放位置保持有效。 */
    private void validate() {
        Score s = session.score();
        int n = s.parts().size();
        part = Math.max(0, Math.min(n - 1, part));
        selection.removeIf(r -> r.part() != part || !ScoreQuery.find(s, r));
        if (lastPlaced != null && (lastPlaced.part() != part || !ScoreQuery.find(s, lastPlaced))) lastPlaced = null;
        clampPlayPos();
    }

    // ---- 插入模式
    void place(PaperView.Target t) {
        int p = part;
        NotatedValue v = value();
        lastPlaced = null;
        if (restMode) {
            edit(s -> t.triplet() != null ? ScoreOps.putTripletRest(s, p, t.staff(), t.triplet())
                    : ScoreOps.putRest(s, p, t.staff(), t.tick(), v));
            return;
        }
        int midi = t.midi();
        if (edit(s -> t.triplet() != null
                ? ScoreOps.putTripletNote(s, p, t.staff(), t.triplet(), midi, t.spelling(), PREVIEW_VELOCITY)
                : ScoreOps.putNote(s, p, t.staff(), t.tick(), v, midi, t.spelling(), PREVIEW_VELOCITY))) {
            int voice = ScoreQuery.voiceOfStaff(currentPart(), t.staff());
            NoteRef ref = new NoteRef(p, voice, t.tick(), midi);
            lastPlaced = voice >= 0 && ScoreQuery.find(session.score(), ref) ? ref : null;
            armed = Accidental.NONE;
            sound(midi);
            String warn = rangeWarning(midi);
            if (warn != null) status.show(StatusLine.Level.WARN, null, warn, now(), StatusLine.INFO_NANOS);
        }
    }

    void removeNote(NoteRef ref) {
        edit(s -> ScoreOps.removeNote(s, ref));
    }

    /** 插入模式：刚放下的音按半音 / 八度调整（一次一个撤销步骤）。没有刚放下的音时返回 false。 */
    boolean nudgeLastPlaced(int amount, boolean octave) {
        NoteRef ref = lastPlaced;
        if (ref == null) return false;
        stopPlayback();
        try {
            ScoreOps.Moved m = octave ? ScoreOps.moveOctave(session.score(), ref, amount)
                    : ScoreOps.moveChromatic(session.score(), ref, amount);
            session.apply(s -> m.score());
            lastPlaced = m.ref();
            sound(m.ref().midi());
        } catch (EditException e) {
            error(e.messageKey());
        }
        validate();
        return true;
    }

    // ---- 选择模式
    void selectOnly(NoteRef ref) {
        selection.clear();
        selection.add(ref);
    }

    void toggleSelected(NoteRef ref) {
        if (!selection.remove(ref)) selection.add(ref);
    }

    void setSelection(Collection<NoteRef> refs) {
        selection.clear();
        selection.addAll(refs);
    }

    void clearSelection() {
        selection.clear();
    }

    /** 当前声部的全部音（所有旋律线）。 */
    List<NoteRef> allNotesOfPart() {
        List<NoteRef> out = new ArrayList<>();
        List<Voice> vs = currentPart().voices();
        for (int vi = 0; vi < vs.size(); vi++) {
            for (Event e : vs.get(vi).events()) {
                if (!(e instanceof ChordEvent c)) continue;
                for (NotePitch p : c.pitches()) out.add(new NoteRef(part, vi, c.tick(), p.midi()));
            }
        }
        return out;
    }

    void selectAll() {
        setSelection(allNotesOfPart());
    }

    void moveSelectionChromatic(int semitones) {
        List<NoteRef> sel = List.copyOf(selection);
        moveSelection(s -> GroupOps.moveChromatic(s, sel, semitones));
    }

    void moveSelectionOctave(int octaves) {
        List<NoteRef> sel = List.copyOf(selection);
        moveSelection(s -> GroupOps.moveOctave(s, sel, octaves));
    }

    /** 整组移音高：一个撤销步骤；有任何一个音移不了就都不动，状态栏说明原因。 */
    private void moveSelection(Function<Score, GroupOps.MovedAll> f) {
        if (selection.isEmpty()) return;
        stopPlayback();
        try {
            GroupOps.MovedAll m = f.apply(session.score());
            rememberSelection();
            session.apply(s -> m.score());
            setSelection(m.refs());
            soundFirst(m.refs());
        } catch (EditException e) {
            error(ScoreOps.ERR_PITCH_OUT_OF_RANGE.equals(e.messageKey())
                    ? "fifteen_key_ensemble.editor.ui.status.group_move_refused" : e.messageKey());
        }
        validate();
    }

    /** 拖动结束：把整组预览结果作为一个撤销步骤提交（before = 拖动前的选中）。 */
    void commitGroupDrag(Score preview, List<NoteRef> before, List<NoteRef> refs) {
        stopPlayback();
        rememberSelection(session.score(), before);
        session.apply(s -> preview);
        setSelection(refs);
        validate();
    }

    void removeSelection() {
        List<NoteRef> sel = List.copyOf(selection);
        if (sel.isEmpty()) return;
        if (edit(s -> GroupOps.removeAll(s, sel))) selection.clear();
    }

    /** 选择模式里按时值按钮：把选中的音所在的事件改成这个时值（带当前的附点开关）。 */
    void applyDurationToSelection() {
        if (selection.isEmpty()) return;
        Set<EventRef> events = new LinkedHashSet<>();
        for (NoteRef r : selection) events.add(r.event());
        NotatedValue v = value();
        // 被前面变长的事件覆盖掉的音不再选中（validate 去掉找不到的）
        edit(s -> GroupOps.setDuration(s, events, v).score());
    }

    void copySelection() {
        if (selection.isEmpty()) {
            info("fifteen_key_ensemble.editor.ui.status.nothing_selected");
            return;
        }
        clipboard = GroupOps.copy(session.score(), selection);
        info("fifteen_key_ensemble.editor.ui.status.copied", " (" + clipboard.noteCount() + ")");
    }

    void cutSelection() {
        if (selection.isEmpty()) {
            info("fifteen_key_ensemble.editor.ui.status.nothing_selected");
            return;
        }
        GroupOps.Clip clip = GroupOps.copy(session.score(), selection);
        List<NoteRef> sel = List.copyOf(selection);
        if (edit(s -> GroupOps.removeAll(s, sel))) {
            clipboard = clip;
            selection.clear();
            info("fifteen_key_ensemble.editor.ui.status.cut", " (" + clip.noteCount() + ")");
        }
    }

    /** 粘贴到播放位置（当前声部）；粘贴出的音成为选中，播放位置移到粘贴区间的终点（连按会接着往后贴）。 */
    void paste() {
        GroupOps.Clip clip = clipboard;
        if (clip == null || clip.isEmpty()) {
            info("fifteen_key_ensemble.editor.ui.status.clipboard_empty");
            return;
        }
        int p = part, at = playPos;
        final GroupOps.Pasted[] res = new GroupOps.Pasted[1];
        if (edit(s -> (res[0] = GroupOps.paste(s, p, at, clip)).score())) {
            setSelection(res[0].refs());
            setPlayPos(res[0].endTick());
            validate();
            // 播放位置被命令移动了：把谱面滚到标记可见
            paper.follow(playPos);
        }
    }

    void undo() {
        stopPlayback();
        paper.cancelDrag();
        Score leaving = session.score();
        List<NoteRef> sel = List.copyOf(selection);
        if (session.undo()) {
            rememberSelection(leaving, sel);
            restoreSelection();
            validate();
        }
    }

    void redo() {
        stopPlayback();
        paper.cancelDrag();
        Score leaving = session.score();
        List<NoteRef> sel = List.copyOf(selection);
        if (session.redo()) {
            rememberSelection(leaving, sel);
            restoreSelection();
            validate();
        }
    }

    // ---- 播放位置

    void setPlayPos(int tick) {
        // 暂停中移动播放位置 = 放弃暂停的位置（下次播放从新的标记开始）；正在播放时标记照旧只移动标记
        if (playback.paused()) stopPlayback();
        playPos = Math.max(0, tick);
        clampPlayPos();
    }

    /** 播放位置不能超出谱面上画出的小节（乐谱变短时夹到最后一个画出的小节的开头）。 */
    private void clampPlayPos() {
        Score s = session.score();
        TimeSigMap ts = s.timeSigs();
        int measures = PaperView.minMeasures(s);
        if (playPos >= ts.measureStartTick(measures)) playPos = ts.measureStartTick(measures - 1);
        if (playPos < 0) playPos = 0;
    }

    /** "第 3 小节 第 2 拍"：拍子不是整数时带小数（第 2.5 拍）。 */
    String positionText() {
        TimeSigMap ts = session.score().timeSigs();
        int m = ts.measureAt(playPos);
        // 弱起小节靠右对齐：拍位从整小节的相对起点算（1 拍弱起 = 第 4 拍）；小节号：弱起 = 0，第一个整小节 = 1
        int start = ts.metricStartTick(m);
        TimeSigMap.Change ch = ts.changeAtMeasure(m);
        double beatTicks = ch.measureTicks() / (double) ch.num();
        double beat = 1 + (playPos - start) / beatTicks;
        String b;
        if (Math.abs(beat - Math.rint(beat)) < 1e-9) {
            b = Long.toString(Math.round(beat));
        } else {
            b = String.format(Locale.ROOT, "%.2f", beat);
            while (b.endsWith("0")) b = b.substring(0, b.length() - 1);
        }
        return tr("fifteen_key_ensemble.editor.ui.position").replace("{0}", Integer.toString(ts.hasPickup() ? m : m + 1)).replace("{1}", b);
    }

    void goHome() {
        setPlayPos(0);
        paper.follow(0);
    }

    // ---- 工具栏状态
    void setDuration(int type) {
        durType = type;
    }

    /** 时值按钮 / 数字键：选择模式下有选中的音时同时改它们的时值。 */
    void durationButton(int type) {
        durType = type;
        triplet &= canTriplet();
        if (mode == EditorMode.SELECT) applyDurationToSelection();
    }

    /** 附点和三连音不能一起用：开一个就关掉另一个。 */
    void toggleDot() {
        dotted = !dotted;
        triplet &= !dotted;
    }

    void toggleTriplet() {
        triplet = !triplet && canTriplet();
        dotted &= !triplet;
    }

    /** 现在的时值能不能写成三连音（全音符不行）。 */
    boolean canTriplet() {
        return mode == EditorMode.INSERT && Triplets.ticks(new NotatedValue(durType, 0)) > 0;
    }

    void toggleRest() {
        restMode = !restMode;
    }

    void toggleAccidental(Accidental a) {
        armed = armed == a ? Accidental.NONE : a;
    }

    // ---- 声部
    void selectPart(int i) {
        if (i == part) return;
        part = i;
        selection.clear();
        lastPlaced = null;
        paper.cancelDrag();
        paper.resetScroll();
    }

    void addPart() {
        Score s = session.score();
        int instrumentId = s.parts().get(part).defaultInstrument();
        Part e = EditorDefaults.emptyPart(""); // 不替作者起名字：没名字的声部由界面按观看者的语言显示
        Part np = new Part(e.name(), instrumentId, e.staffType(), e.voices());
        if (edit(sc -> ScoreOps.addPart(sc, sc.parts().size(), np))) {
            selectPart(session.score().parts().size() - 1);
        }
    }

    void deletePart() {
        int old = part;
        if (edit(s -> ScoreOps.removePart(s, old))) {
            part = Math.min(old, session.score().parts().size() - 1);
            selection.clear();
            lastPlaced = null;
            paper.resetScroll();
        }
    }

    void movePart(int delta) {
        int from = part, to = part + delta;
        if (to < 0 || to >= session.score().parts().size()) return;
        List<NoteRef> sel = List.copyOf(selection);
        selection.clear();
        lastPlaced = null;
        if (edit(s -> ScoreOps.movePart(s, from, to))) {
            part = to;
            // 选中的音随声部一起移动
            for (NoteRef r : sel) selection.add(new NoteRef(to, r.voice(), r.tick(), r.midi()));
            validate();
        } else {
            selection.addAll(sel);
        }
    }

    void renamePart(String name) {
        int p = part;
        edit(s -> ScoreOps.renamePart(s, p, name.strip()));
    }

    void setInstrument(int id) {
        int p = part;
        edit(s -> ScoreOps.setInstrument(s, p, id));
    }

    void setStaffType(StaffType type) {
        int p = part;
        if (edit(s -> ScoreOps.setStaffType(s, p, type))) {
            selection.clear();
            lastPlaced = null;
        }
    }

    // ---- 乐谱设置
    void setTitle(String title) {
        edit(s -> ScoreOps.setTitle(s, title.strip()));
    }

    void setKey(int fifths) {
        edit(s -> ScoreOps.setKey(s, fifths));
    }

    void changeNumerator(int delta) {
        TimeSigMap.Change ts = session.score().timeSigs().changeAtMeasure(0);
        int num = Math.max(1, Math.min(12, ts.num() + delta));
        if (num != ts.num()) edit(s -> ScoreOps.setTimeSignature(s, num, ts.den()));
    }

    void cycleDenominator() {
        TimeSigMap.Change ts = session.score().timeSigs().changeAtMeasure(0);
        int[] d = SidePanel.DENOMINATORS;
        int next = d[0];
        for (int i = 0; i < d.length; i++) {
            if (d[i] == ts.den()) next = d[(i + 1) % d.length];
        }
        int den = next;
        edit(s -> ScoreOps.setTimeSignature(s, ts.num(), den));
    }

    /** 弱起长度的调节步长（tick）：一个分母时值，最大一个八分（4/4 = 半拍，6/8 = 一个八分）。 */
    static int pickupStep(TimeSigMap.Change ts) {
        return Math.min(4 * Score.PPQ / ts.den(), Score.PPQ / 2);
    }

    /** 弱起小节长度加减 steps 步（0 = 没有弱起）；音符跟着移动，会越界或太长时状态栏提示、乐谱不变。 */
    void changePickup(int steps) {
        Score cur = session.score();
        int step = pickupStep(cur.timeSigs().changeAtMeasure(0));
        long target = (long) cur.pickupTicks() + (long) steps * step;
        if (target < 0 || target >= cur.timeSigs().changeAtMeasure(0).measureTicks()) return;
        int delta = (int) target - cur.pickupTicks();
        if (delta != 0 && edit(s -> ScoreOps.setPickup(s, (int) target))) {
            selection.clear();
            lastPlaced = null;
            playPos = Math.max(0, playPos + delta);
            clampPlayPos();
        }
    }

    int bpm() {
        return Math.round(session.score().tempo().initialBpm100() / 100f);
    }

    void changeTempo(int delta) {
        int b = bpm(), nb = Math.max(20, Math.min(300, b + delta));
        if (nb != b) edit(s -> ScoreOps.setTempo(s, nb * 100));
    }

    void setTempoText(String text) {
        String t = text.strip();
        if (t.isEmpty()) return;
        int b;
        try {
            b = Integer.parseInt(t);
        } catch (NumberFormatException e) {
            return;
        }
        edit(s -> ScoreOps.setTempo(s, b * 100));
    }

    // ---- 下拉
    void openInstrumentDropdown() {
        List<EditorHost.InstrumentInfo> list = host.instruments();
        List<String> names = new ArrayList<>();
        int sel = 0;
        int cur = currentPart().defaultInstrument();
        for (int i = 0; i < list.size(); i++) {
            names.add(list.get(i).name());
            if (list.get(i).id() == cur) sel = i;
        }
        if (names.isEmpty()) {
            names.add(instrumentName(cur));
            openDropdown(side.instrument, names, 0, i -> {
            });
            return;
        }
        openDropdown(side.instrument, names, sel, i -> setInstrument(list.get(i).id()));
    }

    void openKeyDropdown() {
        List<String> names = new ArrayList<>();
        for (int f = -7; f <= 7; f++) names.add(SidePanel.keyLabel(this, f));
        int sel = session.score().keySigs().fifthsAt(0) + 7;
        openDropdown(side.key, names, sel, i -> setKey(i - 7));
    }

    private void openDropdown(Button anchor, List<String> items, int sel, java.util.function.IntConsumer pick) {
        commitFocused();
        dropdownButton = anchor;
        dropdown = new Dropdown(anchor.rect, items, sel, side.rowH, pick);
    }

    void closeDropdown() {
        dropdown = null;
        dropdownButton = null;
    }

    // ---- 曲库与署名（决策 #47、#48）
    LibraryView library() {
        LibraryView v = host.library();
        return v == null ? LibraryView.UNKNOWN : v;
    }

    boolean libraryOpen() {
        return libraryPopup != null;
    }

    LibraryPopup libraryPopup() {
        return libraryPopup;
    }

    /** 手里是署了名的总谱，而且没有改过：没有可署的。 */
    boolean signedUnchanged() {
        return library().signed() && !session.isDirty();
    }

    /** 能不能从曲库取：手里这张没署名，谱子里一个音都没有。 */
    boolean canTake() {
        return !library().signed() && !hasNotes(session.score());
    }

    void toggleLibrary() {
        if (libraryPopup != null) {
            closeLibrary();
            return;
        }
        commitFocused();
        closeDropdown();
        libraryPopup = new LibraryPopup(this, bottom.library, side.rowH);
    }

    void closeLibrary() {
        libraryPopup = null;
    }

    /** 点了“署名”：能更新曲库里原来那首时先问“更新 / 另出一版”，否则直接出一版。 */
    void signClicked() {
        LibraryView v = library();
        if (!v.known() || savePending || signedUnchanged()) return;
        if (v.update() == null) {
            requestSign(false);
            return;
        }
        closeLibrary();
        List<String> items = List.of(tr("fifteen_key_ensemble.editor.sign.update").replace("{0}", v.updateTitle()), tr("fifteen_key_ensemble.editor.sign.new"));
        openDropdown(bottom.sign, items, 0, i -> requestSign(i == 0));
    }

    /**
     * 署名。先在本地挡掉服务端一定会拒绝的情况（没有音、没有标题、重名、槽满），省得白发一趟；服务端还会再查一遍。
     *
     * @param update true = 更新曲库里原来那首；false = 新出一首
     */
    void requestSign(boolean update) {
        if (savePending) return;
        commitFocused();
        LibraryView v = library();
        Score s = session.score();
        String title = s.meta().title().strip();
        long t = now();
        if (!hasNotes(s)) {
            status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.sign.error.empty", "", t, StatusLine.ERROR_NANOS);
            return;
        }
        if (title.isEmpty()) {
            status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.sign.error.no_title", "", t, StatusLine.ERROR_NANOS);
            focusField(side.titleField);
            return;
        }
        UUID self = update ? v.update() : null;
        for (LibraryView.Entry e : v.pieces()) {
            if (!e.id().equals(self) && Library.sameTitle(e.title(), title)) {
                status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.sign.error.name_taken", "", t, StatusLine.ERROR_NANOS);
                focusField(side.titleField);
                return;
            }
        }
        if (!update && v.pieces().size() >= v.slots()) {
            status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.sign.error.full", "", t, StatusLine.ERROR_NANOS);
            return;
        }
        savePending = true;
        saveRequested = s;
        status.show(StatusLine.Level.INFO, "fifteen_key_ensemble.editor.signing", "", t, SAVE_STATUS_NANOS);
        host.sign(s, update);
    }

    /** 点了曲库里的一首：取到手里这张还没写东西的总谱上。返回 true = 请求已经发出（弹出层可以关了）。 */
    boolean takeFromLibrary(LibraryView.Entry e) {
        long t = now();
        if (!canTake()) {
            status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.library.error.not_blank", "", t, StatusLine.ERROR_NANOS);
            return false;
        }
        if (!e.readable()) {
            status.show(StatusLine.Level.WARN, "fifteen_key_ensemble.editor.library.error.unreadable", "", t, StatusLine.ERROR_NANOS);
            return false;
        }
        if (!taking) {
            taking = true;
            status.show(StatusLine.Level.INFO, "fifteen_key_ensemble.editor.library.taking", "", t, SAVE_STATUS_NANOS);
            host.takeFromLibrary(e.id());
        }
        return true;
    }

    void removeFromLibrary(LibraryView.Entry e) {
        removing = e.id();
        host.removeFromLibrary(e.id());
    }

    /** 每帧：刚才要拿掉的那首已经不在曲库里了，就提示一句。 */
    private void noticeRemoved(long t) {
        if (removing == null) return;
        for (LibraryView.Entry e : library().pieces()) {
            if (e.id().equals(removing)) return;
        }
        removing = null;
        status.show(StatusLine.Level.OK, "fifteen_key_ensemble.editor.library.removed", "", t, StatusLine.INFO_NANOS);
    }

    // ---- 输入框
    void focusField(TextField f) {
        if (focused == f) return;
        commitFocused();
        focused = f;
        f.focus();
    }

    private void commitFocused() {
        TextField f = focused;
        focused = null;
        if (f != null) f.commit();
    }

    // ---- 发声
    int currentInstrument() {
        return currentPart().defaultInstrument();
    }

    /** 用当前声部的乐器试听一个音，约 0.3 秒后松开。 */
    void sound(int midi) {
        int instr = currentInstrument();
        previewOffs.removeIf(o -> o[0] == instr && o[1] == midi);
        host.noteOn(instr, midi, PREVIEW_VELOCITY);
        previewOffs.add(new long[]{instr, midi, now() + PREVIEW_NANOS});
    }

    private void soundFirst(List<NoteRef> refs) {
        if (!refs.isEmpty()) sound(refs.get(0).midi());
    }

    /** 超出当前乐器音域时的提示文字；在音域内为 null。 */
    String rangeWarning(int midi) {
        EditorHost.InstrumentInfo info = instrumentInfo(currentInstrument());
        if (info == null || (midi >= info.minMidi() && midi <= info.maxMidi())) return null;
        return tr("fifteen_key_ensemble.editor.ui.status.out_of_range") + " (" + info.name() + ": "
                + StaffPitch.name(info.minMidi(), null) + "–" + StaffPitch.name(info.maxMidi(), null) + ")";
    }

    private void pump() {
        long t = now();
        for (int i = 0; i < previewOffs.size(); i++) {
            long[] o = previewOffs.get(i);
            if (t - o[2] >= 0) {
                host.noteOff((int) o[0], (int) o[1]);
                previewOffs.remove(i--);
            }
        }
        playback.pump(t, host);
    }

    private void releasePreviews() {
        for (long[] o : previewOffs) host.noteOff((int) o[0], (int) o[1]);
        previewOffs.clear();
    }

    // ---- 播放
    /** 空格：在播放就停止，否则播放（暂停中就是继续）。 */
    void togglePlayback() {
        if (playback.playing()) stopPlayback();
        else startPlayback();
    }

    /**
     * 播放：已暂停就从暂停的位置继续，否则从播放位置（恰好这个 tick）开始播放全部声部；播放位置标记本身不动。
     * 正在播放时什么都不做（播放键此时不可用）。
     */
    void startPlayback() {
        if (playback.playing()) return;
        commitFocused();
        Score s = session.score();
        if (playback.paused()) {
            if (!playback.resume(s, now())) info("fifteen_key_ensemble.editor.ui.status.nothing_to_play");
            else playback.pump(now(), host);
            return;
        }
        if (!playback.start(s, playPos, now())) info("fifteen_key_ensemble.editor.ui.status.nothing_to_play");
        else playback.pump(now(), host);
    }

    /** 暂停：声音停下、播放线停在当前位置；再播放从那里继续。没在播放时什么都不做。 */
    void pausePlayback() {
        playback.pause(now(), host);
    }

    /** 停止（同时取消暂停）：播放线消失，播放位置标记不动，下次从标记开始。 */
    void stopPlayback() {
        if (playback.playing() || playback.paused()) playback.stop(host);
    }

    /** 循环开关（整首）；播放中也可以切换。 */
    void toggleLoop() {
        playback.setLoop(!playback.loop());
    }

    // ---- 保存
    void requestSave() {
        if (savePending) return;
        commitFocused();
        savePending = true;
        saveRequested = session.score();
        status.show(StatusLine.Level.INFO, "fifteen_key_ensemble.editor.saving", "", now(), SAVE_STATUS_NANOS);
        host.save(saveRequested);
    }

    @Override
    public void onSaveResult(boolean ok, int version, String messageKey) {
        savePending = false;
        // “从曲库取”“从曲库里拿掉”不成也从这里回来：这份内容还得留着
        if (!ok) {
            taking = false;
            removing = null;
        }
        if (ok) {
            // 等待结果期间又改过的话，当前内容并没有存下来，保持"未保存"
            if (saveRequested != null && session.score().equals(saveRequested)) session.markSaved();
            String key = messageKey == null || messageKey.isEmpty() ? "fifteen_key_ensemble.editor.saved" : messageKey;
            // 存下来了、但署名没成（服务端给的是 …error… 的提示）：用警告色，多留一会儿
            boolean warn = key.contains(".error.");
            status.show(warn ? StatusLine.Level.WARN : StatusLine.Level.OK, key, "", now(),
                    warn ? StatusLine.ERROR_NANOS : StatusLine.INFO_NANOS);
        } else {
            String key = messageKey == null || messageKey.isEmpty() ? "fifteen_key_ensemble.editor.ui.status.save_failed" : messageKey;
            status.show(StatusLine.Level.ERROR, key, "", now(), StatusLine.ERROR_NANOS);
        }
        saveRequested = null;
    }

    @Override
    public void onClose() {
        commitFocused();
        stopPlayback();
        releasePreviews();
        paper.cancelDrag();
        if (!taking && session.isDirty() && !(savePending && session.score().equals(saveRequested))) {
            host.save(session.score());
        }
    }

    // ================================================================== EditorUi

    @Override
    public void resize(int width, int height) {
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        closeDropdown();
        closeLibrary();
        if (canvas != null) layoutAll(canvas);
    }

    /** 各区域的位置（工具栏、左侧栏、谱面、下方栏）。 */
    List<UiRect> regions() {
        return List.of(toolbar.rect, side.rect, paper.rect, bottom.rect);
    }

    private void layoutAll(ScoreCanvas c) {
        int w = width, h = height;
        boolean small = h < 300 || w < 520;
        boolean large = h >= 700 && w >= 1000;
        int m = small ? 1 : 3;
        int g = 2;
        int tbH = small ? 16 : large ? 24 : 20;
        int bbH = small ? 14 : large ? 20 : 17;
        int row = small ? 12 : large ? 17 : 15;
        int sideW = Math.max(100, Math.min(large ? 230 : 200, Math.round(w * 0.27f)));
        sideW = Math.min(sideW, Math.max(0, w / 2));
        int midY = m + tbH + g;
        int midH = Math.max(0, h - 2 * m - tbH - bbH - 2 * g);
        UiRect tb = new UiRect(m, m, Math.max(0, w - 2 * m), tbH);
        UiRect bb = new UiRect(m, h - m - bbH, Math.max(0, w - 2 * m), bbH);
        UiRect sd = new UiRect(m, midY, sideW, midH);
        UiRect pp = new UiRect(m + sideW + g, midY, Math.max(0, w - 2 * m - sideW - g), midH);
        paper.rect = pp;
        toolbar.layout(c, tb);
        side.layout(c, sd, row);
        bottom.layout(c, bb);
    }

    /** 底栏平时显示的、当前模式的操作提示。 */
    String hintKey() {
        return switch (mode) {
            case VIEW -> "fifteen_key_ensemble.editor.ui.hint_view";
            case SELECT -> "fifteen_key_ensemble.editor.ui.hint_select";
            case INSERT -> restMode ? "fifteen_key_ensemble.editor.ui.hint_insert_rest" : "fifteen_key_ensemble.editor.ui.hint_insert";
        };
    }

    @Override
    public void render(ScoreCanvas c, int mouseX, int mouseY) {
        canvas = c;
        if (width <= 0 || height <= 0) return;
        paper.setPixelScale(c.pixelScale());
        pump();
        layoutAll(c);
        long t = now();
        noticeRemoved(t);
        boolean overlay = dropdown != null || libraryPopup != null;
        // 只有插入模式有预览音符
        PaperView.Target target = mode == EditorMode.INSERT && !overlay && !paper.dragging()
                ? paper.targetAt(mouseX, mouseY) : null;
        hoverWarning = target != null && !restMode ? rangeWarning(target.midi()) : null;
        float playhead = playback.playheadTick(t);
        if (playhead >= 0) {
            nearbyLast = -1;
            if (playback.playing()) paper.follow(playhead); // 暂停时不拽着谱面走，可以自己翻看
        } else {
            // 决策 #42：附近音乐盒在放同一首曲子时画它的播放线。刚出现时滚过去；之后只在它换行、而且换行前那一行
            // 还在眼前时才跟着滚——自己翻到别处就不拽回来。正在拖动（拖音、框选）时不动谱面
            float near = nearby.tick(session.score(), host.nearbyPlayback());
            if (near >= 0) {
                boolean turn = nearbyLast < 0 || !paper.sameSystem(nearbyLast, near) && paper.showing(nearbyLast);
                if (turn && !paper.dragging()) paper.follow(near);
                playhead = near;
            }
            nearbyLast = near;
        }

        paper.draw(c, mouseX, mouseY, target, playhead);
        toolbar.draw(c, mouseX, mouseY);
        boolean caretOn = (t / 500_000_000L) % 2 == 0;
        side.draw(c, mouseX, mouseY, caretOn);
        String statusText;
        int statusColor;
        if (status.active(t)) {
            statusText = (status.key() != null ? tr(status.key()) : "") + status.suffix();
            statusColor = StatusLine.color(status.level());
        } else if (hoverWarning != null) {
            statusText = hoverWarning;
            statusColor = UiTheme.WARN;
        } else {
            statusText = tr(hintKey());
            statusColor = UiTheme.TEXT_SECONDARY;
        }
        bottom.draw(c, mouseX, mouseY, statusText, statusColor);

        if (dropdown != null) {
            dropdown.place(c, width, height, bottom.rect.y() - 1);
            dropdown.draw(c, mouseX, mouseY);
        } else if (libraryPopup != null) {
            libraryPopup.place(c, width, toolbar.rect.bottom(), bottom.rect.y() - 1);
            libraryPopup.draw(c, mouseX, mouseY);
        } else if (target != null && !paper.dragging()) {
            float[] p = paper.targetPoint(target);
            drawTooltip(c, ghostLabel(target), Math.round(p[0]) + 10, Math.round(p[1]) - 16, paper.rect);
        } else {
            String tip = toolbar.tooltipAt(mouseX, mouseY);
            if (tip == null) tip = side.tooltipAt(mouseX, mouseY);
            if (tip == null) tip = bottom.tooltipAt(mouseX, mouseY);
            if (tip != null) drawTooltip(c, tip, mouseX + 8, mouseY - 14, new UiRect(0, 0, width, height));
        }
    }

    String ghostLabel(PaperView.Target t) {
        String dur = (dotted ? tr("fifteen_key_ensemble.editor.ui.dur.dotted") : t.triplet() != null ? tr("fifteen_key_ensemble.editor.ui.dur.triplet") : "")
                + tr((restMode ? "fifteen_key_ensemble.editor.ui.rest." : "fifteen_key_ensemble.editor.ui.dur.") + DUR_NAMES[durType]);
        if (restMode) return dur;
        return StaffPitch.name(t.midi(), t.spelling()) + " · " + dur;
    }

    static final String[] DUR_NAMES = {"whole", "half", "quarter", "eighth", "sixteenth", "thirty_second"};

    private void drawTooltip(ScoreCanvas c, String text, int x, int y, UiRect bounds) {
        int maxW = Math.max(0, bounds.w() - 4);
        String t = Gfx.fit(c, text, maxW - 6);
        if (t.isEmpty()) return;
        int w = c.textWidth(t) + 6, h = 12;
        x = Math.max(bounds.x() + 2, Math.min(x, bounds.right() - 2 - w));
        // 上方放不下时放到参考点下方（不挡住鼠标所指的东西）
        if (y < bounds.y() + 2) y += h + 18;
        y = Math.max(bounds.y() + 2, Math.min(y, bounds.bottom() - 2 - h));
        UiRect r = new UiRect(x, y, w, h);
        Gfx.block(c, r, UiTheme.TOOLTIP_BG);
        Gfx.outline(c, r, UiTheme.SEPARATOR);
        c.text(t, x + 3, y + UiTheme.textDy(h), UiTheme.TEXT);
    }

    @Override
    public void tick() {
        pump();
    }

    /**
     * 鼠标事件前取外壳报告的、此刻真正按着的 Ctrl/Shift（{@link EditorHost#heldModifiers}）；
     * 外壳不知道（-1）时保留按键事件记下的状态（{@link #trackModifiers}）。
     */
    private void syncModifiers() {
        int m = host.heldModifiers();
        if (m < 0) return;
        shiftDown = (m & Keys.MOD_SHIFT) != 0;
        ctrlDown = (m & Keys.MOD_CONTROL) != 0;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        syncModifiers();
        if (dropdown != null) {
            if (button != 0 || dropdown.click(x, y)) closeDropdown();
            return true;
        }
        if (libraryPopup != null) {
            if (button != 0 || libraryPopup.click(x, y)) closeLibrary();
            return true;
        }
        if (focused != null && !focused.rect.contains(x, y)) commitFocused();
        if (toolbar.rect.contains(x, y) || side.rect.contains(x, y) || bottom.rect.contains(x, y)) {
            if (button != 0) return true;
            if (toolbar.click(x, y)) return true;
            if (side.click(x, y)) return true;
            return bottom.click(x, y);
        }
        return paper.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        syncModifiers();
        return paper.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        syncModifiers();
        return paper.mouseDragged(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (dropdown != null) {
            if (dropdown.popup().contains(x, y)) dropdown.scrollBy(delta > 0 ? -1 : 1);
            return true;
        }
        if (libraryPopup != null) {
            if (libraryPopup.popup().contains(x, y)) libraryPopup.scrollBy(delta > 0 ? -1 : 1);
            return true;
        }
        if (side.scroll(x, y, delta)) return true;
        if (paper.mouseScrolled(x, y, delta)) return true;
        return toolbar.rect.contains(x, y) || bottom.rect.contains(x, y);
    }

    private static boolean isModifierKey(int key) {
        return key == Keys.LEFT_SHIFT || key == Keys.RIGHT_SHIFT || key == Keys.LEFT_CONTROL || key == Keys.RIGHT_CONTROL;
    }

    /** 记下 Ctrl/Shift 的状态（鼠标事件不带修饰键）：修饰键本身按下/松开时直接记，其它键按事件里的修饰键位校正。 */
    private void trackModifiers(int key, int mods, boolean pressed) {
        if (key == Keys.LEFT_SHIFT || key == Keys.RIGHT_SHIFT) shiftDown = pressed;
        else if (key == Keys.LEFT_CONTROL || key == Keys.RIGHT_CONTROL) ctrlDown = pressed;
        else {
            shiftDown = (mods & Keys.MOD_SHIFT) != 0;
            ctrlDown = (mods & Keys.MOD_CONTROL) != 0;
        }
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int mods) {
        trackModifiers(key, mods, true);
        if (focused != null) {
            focused.keyPressed(key, mods);
            if (!focused.focused()) focused = null;
            return true;
        }
        if (dropdown != null) {
            if (key == Keys.ESCAPE || dropdown.key(key)) closeDropdown();
            return true;
        }
        if (libraryPopup != null) {
            if (key == Keys.ESCAPE) closeLibrary();
            return true;
        }
        if (isModifierKey(key)) return false;
        boolean ctrl = (mods & Keys.MOD_CONTROL) != 0;
        boolean shift = (mods & Keys.MOD_SHIFT) != 0;
        boolean select = mode == EditorMode.SELECT, insert = mode == EditorMode.INSERT;
        if (ctrl) {
            switch (key) {
                case Keys.Z -> {
                    if (!editingEnabled()) return false;
                    if (shift) redo();
                    else undo();
                    return true;
                }
                case Keys.Y -> {
                    if (!editingEnabled()) return false;
                    redo();
                    return true;
                }
                case Keys.S -> {
                    requestSave();
                    return true;
                }
                case Keys.UP, Keys.DOWN -> {
                    int d = key == Keys.UP ? 1 : -1;
                    if (select && !selection.isEmpty()) {
                        moveSelectionOctave(d);
                        return true;
                    }
                    return insert && nudgeLastPlaced(d, true);
                }
                case Keys.A -> {
                    if (!select) return false;
                    selectAll();
                    return true;
                }
                case Keys.C -> {
                    if (!select) return false;
                    copySelection();
                    return true;
                }
                case Keys.X -> {
                    if (!select) return false;
                    cutSelection();
                    return true;
                }
                case Keys.V -> {
                    if (!select) return false;
                    paste();
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        int digit = key >= Keys.KEY_2 && key <= Keys.KEY_7 ? key - Keys.KEY_0
                : key >= Keys.KP_2 && key <= Keys.KP_7 ? key - Keys.KP_0 : -1;
        if (digit >= 0) {
            if (!editingEnabled()) return false;
            durationButton(7 - digit);
            return true;
        }
        switch (key) {
            case Keys.V -> {
                setMode(EditorMode.VIEW);
                return true;
            }
            case Keys.S -> {
                setMode(EditorMode.SELECT);
                return true;
            }
            case Keys.N -> {
                setMode(EditorMode.INSERT);
                return true;
            }
            case Keys.HOME -> {
                goHome();
                return true;
            }
            case Keys.KEY_0, Keys.KP_0 -> {
                if (!editingEnabled()) return false;
                toggleRest();
                return true;
            }
            case Keys.T -> {
                if (!canTriplet()) return false;
                toggleTriplet();
                return true;
            }
            case Keys.PERIOD, Keys.KP_DECIMAL -> {
                if (!editingEnabled()) return false;
                toggleDot();
                return true;
            }
            case Keys.UP, Keys.DOWN -> {
                int d = key == Keys.UP ? 1 : -1;
                if (select && !selection.isEmpty()) {
                    moveSelectionChromatic(d);
                    return true;
                }
                return insert && nudgeLastPlaced(d, false);
            }
            case Keys.DELETE, Keys.BACKSPACE -> {
                if (!select || selection.isEmpty()) return false;
                removeSelection();
                return true;
            }
            case Keys.SPACE -> {
                togglePlayback();
                return true;
            }
            case Keys.ESCAPE -> {
                if (select && !selection.isEmpty()) {
                    paper.cancelDrag();
                    selection.clear();
                    return true;
                }
                if (mode != EditorMode.VIEW) {
                    setMode(EditorMode.VIEW);
                    return true;
                }
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int mods) {
        trackModifiers(key, mods, false);
        return focused != null;
    }

    @Override
    public boolean charTyped(char ch, int mods) {
        if (focused == null) return false;
        focused.charTyped(ch);
        return true;
    }
}
