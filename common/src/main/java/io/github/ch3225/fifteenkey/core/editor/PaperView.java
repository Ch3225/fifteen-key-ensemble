package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.EditException;
import io.github.ch3225.fifteenkey.core.edit.GroupOps;
import io.github.ch3225.fifteenkey.core.edit.NoteRef;
import io.github.ch3225.fifteenkey.core.edit.ScoreOps;
import io.github.ch3225.fifteenkey.core.edit.ScoreQuery;
import io.github.ch3225.fifteenkey.core.edit.Triplets;
import io.github.ch3225.fifteenkey.core.engrave.Engraver;
import io.github.ch3225.fifteenkey.core.engrave.Ghost;
import io.github.ch3225.fifteenkey.core.engrave.GlyphAtlas.Glyph;
import io.github.ch3225.fifteenkey.core.engrave.HeadKey;
import io.github.ch3225.fifteenkey.core.engrave.Hit;
import io.github.ch3225.fifteenkey.core.engrave.LayoutParams;
import io.github.ch3225.fifteenkey.core.engrave.PageLayout;
import io.github.ch3225.fifteenkey.core.engrave.Rect;
import io.github.ch3225.fifteenkey.core.engrave.RenderState;
import io.github.ch3225.fifteenkey.core.engrave.ScoreCanvas;
import io.github.ch3225.fifteenkey.core.notate.Accidental;
import io.github.ch3225.fifteenkey.core.notate.Clef;
import io.github.ch3225.fifteenkey.core.notate.Element;
import io.github.ch3225.fifteenkey.core.notate.Head;
import io.github.ch3225.fifteenkey.core.notate.NotatedMeasure;
import io.github.ch3225.fifteenkey.core.notate.NotatedPart;
import io.github.ch3225.fifteenkey.core.notate.NotatedStaff;
import io.github.ch3225.fifteenkey.core.notate.NotatedVoice;
import io.github.ch3225.fifteenkey.core.notate.Notator;
import io.github.ch3225.fifteenkey.core.notate.StaffPitch;
import io.github.ch3225.fifteenkey.core.score.Event;
import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 谱面：当前声部排版后画在浅色纸上，可纵向滚动。鼠标的含义由模式决定（{@link EditorMode}）：
 * <ul>
 *   <li>浏览：左键 = 移动播放位置（吸附到该小节的拍点与画出的元素起点）并试听那里开始的音。</li>
 *   <li>选择：左键符头 = 选中（Ctrl/Shift 切换）；拖选中的符头 = 整组按谱表位置改音高；空白处拖 = 框选；
 *       空白处单击 = 取消选中并移动播放位置。</li>
 *   <li>插入：悬停显示预览音符；左键放音（或休止）；右键删除目标上的音。</li>
 * </ul>
 * 播放位置画成一条带小三角的竖线（画在符号下面），任何模式下都在。排版只在乐谱、声部、纸宽或谱线间距变化时重做。
 */
final class PaperView {
    /** 名义谱线间距（GUI 像素），实际取整数个物理像素。 */
    static final float STAFF_SPACE = 5f;
    /** 最后一个音之后至少留的空小节数。 */
    static final int EMPTY_MEASURES_AFTER = 4;
    static final int MIN_MIDI = 21, MAX_MIDI = 116;
    static final int SCROLLBAR_W = 3;
    static final int PAD_TOP = 2;
    static final int WHEEL_STEP = 24;
    /** 按下后移动超过这么多 GUI 像素才算拖动（否则是单击）。 */
    static final double CLICK_SLOP = 2.0;

    /**
     * 插入模式鼠标处的目标（吸附后的 tick + 最近的谱表位置）。midi/spelling 在休止模式下无意义。
     * head = 该谱表旋律线上在这个 tick 开始（或延音片段在这里开始）、且在这个位置有符头的音（右键删除它）。
     * triplet = 放在三连音的哪个位置，null = 普通的音。
     */
    record Target(int system, int staff, int tick, int position, int midi, Spelling spelling, Accidental shown,
                  NoteRef head, Triplets.Slot triplet) {
    }

    /** 浏览 / 选择模式下点到的播放位置。 */
    record Position(int tick, int staff) {
    }

    private final ScoreEditorUi ui;
    UiRect rect = UiRect.EMPTY;
    private float scroll;

    // 排版缓存
    private PageLayout layout;
    private NotatedPart notated;
    private Score layoutScore;
    private int layoutPart = -1;
    private float layoutWidth = -1, layoutSpace = -1;
    private float pixelScale = 1f;

    // 选择模式：拖动选中的音改音高
    private NoteRef dragAnchor;
    private List<NoteRef> dragRefs;
    private Score dragStartScore;
    private double dragStartX, dragStartY;
    private int dragSteps;
    private boolean dragMoved;
    private boolean dragAnchorWasSelected;
    private Score dragPreview;
    private List<NoteRef> dragPreviewRefs;

    // 选择模式：框选
    private boolean boxActive;
    private boolean boxMoved;
    private boolean boxAdditive;
    private double boxX0, boxY0, boxX1, boxY1;
    private List<NoteRef> boxBase = List.of();

    /** 上一帧画出的预览音符（测试用；没有为 null）。 */
    Ghost drawnGhost;

    PaperView(ScoreEditorUi ui) {
        this.ui = ui;
    }

    void setPixelScale(float ps) {
        this.pixelScale = ps > 0 ? ps : 1f;
    }

    /** 谱线间距：最接近 5 的整数个物理像素，且至少 8 个物理像素（游戏里的字形贴图再小就不平滑）。 */
    float staffSpace() {
        return Math.max(MIN_STAFF_SPACE_PX, Math.round(STAFF_SPACE * pixelScale)) / pixelScale;
    }

    /** 谱线间距的下限（物理像素）。 */
    static final int MIN_STAFF_SPACE_PX = 8;

    float pageWidth() {
        return Math.max(40, rect.w() - SCROLLBAR_W - 2);
    }

    /** 当前（必要时重新）排好的谱面。 */
    PageLayout layout() {
        Score s = displayScore();
        float w = pageWidth(), sp = staffSpace();
        if (layout == null || s != layoutScore || ui.part != layoutPart || w != layoutWidth || sp != layoutSpace) {
            int part = Math.max(0, Math.min(s.parts().size() - 1, ui.part));
            LayoutParams p = new LayoutParams(w, sp, 2.4f * sp, 1.6f * sp, 1.6f * sp, 7f * sp);
            notated = Notator.notate(s, part, minMeasures(s));
            layout = Engraver.layout(notated, p);
            layoutScore = s;
            layoutPart = ui.part;
            layoutWidth = w;
            layoutSpace = sp;
            clampScroll();
        }
        return layout;
    }

    /** 至少 = 写满的小节数 + 4 个空小节（全谱最后一个音之后）。 */
    static int minMeasures(Score s) {
        int end = s.endTick();
        int filled = 0;
        if (end > 0) {
            TimeSigMap ts = s.timeSigs();
            int m = ts.measureAt(end);
            filled = ts.measureStartTick(m) == end ? m : m + 1;
        }
        return filled + EMPTY_MEASURES_AFTER;
    }

    /** 拖动中显示预览乐谱，否则显示会话里的乐谱。 */
    Score displayScore() {
        return dragPreview != null ? dragPreview : ui.session.score();
    }

    /** 正在拖动选中的音（改音高）或正在框选。 */
    boolean dragging() {
        return dragAnchor != null || boxActive;
    }

    /** 正在拉框选矩形（已经拖动过、矩形可见）。 */
    boolean boxVisible() {
        return boxActive && boxMoved;
    }

    float originX() {
        return rect.x() + 1;
    }

    float originY() {
        return rect.y() + PAD_TOP - scroll;
    }

    float scroll() {
        return scroll;
    }

    void setScroll(float v) {
        scroll = v;
        clampScroll();
    }

    float maxScroll() {
        if (layout == null) return 0;
        return Math.max(0, layout.height() + PAD_TOP - rect.h());
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
    }

    void resetScroll() {
        scroll = 0;
    }

    /** 屏幕坐标的命中测试（不在纸面内为 NONE）。 */
    Hit hit(double mx, double my) {
        if (!rect.contains(mx, my)) return Hit.NONE;
        return layout().hitTest((float) (mx - originX()), (float) (my - originY()));
    }

    // ------------------------------------------------------------------ 插入模式的目标

    /**
     * 插入模式鼠标处的目标：吸附 tick 和最近的谱表位置，以及那里已有的符头（见 {@link Target}）。
     * 不在谱表上、或那里没有符头而音高超出 21..116 时为 null。
     */
    Target targetAt(double mx, double my) {
        return targetAt(mx, my, false);
    }

    /** @param delete 右键删除用：哪个音都点得到，不管现在选的时值和三连音开关 */
    private Target targetAt(double mx, double my, boolean delete) {
        Hit h = hit(mx, my);
        if (h.kind() == Hit.Kind.NONE) return null;
        PageLayout l = layout();
        float x = (float) (mx - originX()), y = (float) (my - originY());
        int staff = h.staff(), measure = h.measure(), pos = h.staffPosition();
        if (h.kind() == Hit.Kind.HEAD) {
            // 鼠标落在符头的命中范围里：仍按鼠标本身的 y、x 取位置和小节
            float ss = l.params().staffSpace();
            pos = Math.round((l.staffTop(h.system(), staff) + 4 * ss - y) / (ss / 2f));
            measure = measureAtX(l, h.system(), h.measure(), x);
        }
        Score s = displayScore();
        Part p = s.parts().get(ui.part);
        Clef clef = Clef.forStaff(p.staffType(), staff);
        int grid = new NotatedValue(ui.durType, 0).nominalTicks();
        Triplets.Slot slot = null;
        int tick;
        if (delete) {
            tick = snapTarget(l, h.system(), measure, staff, x, grid, List.of());
        } else {
            int voice = ScoreQuery.voiceOfStaff(p, staff);
            List<Event> events = voice < 0 ? List.of() : p.voices().get(voice).events();
            List<Triplets.Slot> slots = ui.dotted ? List.of()
                    : Triplets.slots(s.timeSigs(), measure, events, new NotatedValue(ui.durType, 0), ui.triplet);
            if (ui.triplet && slots.isEmpty()) return null; // 小节太短，放不下这么长的一组
            int plain = ui.triplet ? -1 : snapTarget(l, h.system(), measure, staff, x, grid, events);
            tick = plain;
            float best = plain < 0 ? Float.MAX_VALUE : Math.abs(l.xOfTick(h.system(), plain) - x);
            for (Triplets.Slot t : slots) {
                float d = Math.abs(l.xOfTick(h.system(), t.tick()) - x);
                if (d < best || d == best && t.tick() == plain) {
                    best = d;
                    tick = t.tick();
                    slot = t;
                }
            }
        }
        NoteRef head = headAt(staff, tick, pos);
        int fifths = s.keySigs().fifthsAt(tick);
        int midi;
        Spelling sp;
        Accidental shown = Accidental.NONE;
        if (ui.armed != Accidental.NONE) {
            int alter = switch (ui.armed) {
                case SHARP -> 1;
                case FLAT -> -1;
                default -> 0;
            };
            midi = StaffPitch.midiOf(pos, clef, alter);
            sp = new Spelling(Math.floorMod(pos + clef.bottomLineStep(), 7), alter);
            shown = ui.armed;
        } else {
            midi = StaffPitch.midiAt(pos, clef, fifths);
            sp = StaffPitch.spellingAt(pos, clef, fifths);
        }
        if (head == null && !ui.restMode && (midi < MIN_MIDI || midi > MAX_MIDI)) return null;
        return new Target(h.system(), staff, tick, pos, midi, sp, shown, head, slot);
    }

    /**
     * 目标 tick：候选 = 小节内所选时值的格点 ∪ 该小节里当前声部 staff 行旋律线上画出的所有元素（音符、休止、延音片段）的起点，
     * 取 x 离鼠标最近的候选。这样选着四分时值也能点中反拍八分上的音、或从它的位置开始放音；空小节仍是格点吸附。
     *
     * @param avoid 这些事件里的连音，除了每组的起点都不算候选：普通的音只能从一组连音的开头放（整组换掉）
     */
    int snapTarget(PageLayout l, int system, int measure, int staff, float x, int grid, List<Event> avoid) {
        layout();
        if (notated == null || notated.measures().isEmpty()) return l.snapTick(measure, x, grid);
        NotatedMeasure m = measure(measure);
        int start = m.startTick(), end = m.endTick();
        int best = start;
        float bestD = Float.MAX_VALUE;
        if (grid > 0) {
            for (int t = start; t < end; t += grid) {
                if (Triplets.inside(avoid, t)) continue;
                float d = Math.abs(l.xOfTick(system, t) - x);
                if (d < bestD) {
                    bestD = d;
                    best = t;
                }
            }
        }
        Part p = displayScore().parts().get(ui.part);
        int voice = ScoreQuery.voiceOfStaff(p, staff);
        if (voice >= 0) {
            for (NotatedStaff st : m.staves()) {
                if (st.staff() != staff) continue;
                for (NotatedVoice v : st.voices()) {
                    if (v.voiceIndex() != voice) continue;
                    for (Element e : v.elements()) {
                        int t = e.tick();
                        if (t < start || t >= end || Triplets.inside(avoid, t)) continue;
                        float d = Math.abs(l.xOfTick(system, t) - x);
                        // 距离相同时格点优先（保持原来的吸附结果）
                        if (d < bestD) {
                            bestD = d;
                            best = t;
                        }
                    }
                }
            }
        }
        return best;
    }

    private NotatedMeasure measure(int index) {
        return notated.measures().get(Math.max(0, Math.min(notated.measures().size() - 1, index)));
    }

    /** 行 system 里 x 所在的小节（与 hitTest 取谱表命中时的小节规则相同：第一个右小节线在 x 右边的小节）。 */
    private static int measureAtX(PageLayout l, int system, int near, float x) {
        int first = near;
        while (first > 0 && l.systemOfMeasure(first - 1) == system) first--;
        int j = first;
        while (j + 1 < l.measureCount() && l.systemOfMeasure(j + 1) == system && x >= l.measureBounds(j).right()) j++;
        return j;
    }

    /**
     * 当前声部 staff 行谱表的旋律线上，在 tick 开始的音符片段（事件本身或其延音片段）里位于 position 的符头；没有为 null。
     * 返回的 NoteRef 指向该事件（tick = 事件起点）。
     */
    NoteRef headAt(int staff, int tick, int position) {
        layout();
        Score s = displayScore();
        Part p = s.parts().get(ui.part);
        int voice = ScoreQuery.voiceOfStaff(p, staff);
        if (voice < 0 || notated == null || notated.measures().isEmpty()) return null;
        NotatedMeasure m = measure(layout.measureAtTick(tick));
        for (NotatedStaff st : m.staves()) {
            if (st.staff() != staff) continue;
            for (NotatedVoice v : st.voices()) {
                if (v.voiceIndex() != voice) continue;
                for (Element e : v.elements()) {
                    if (e.isRest() || e.tick() != tick || e.sourceEvent() < 0) continue;
                    for (Head hd : e.heads()) {
                        if (hd.staffPosition() == position) {
                            int eventTick = p.voices().get(voice).events().get(e.sourceEvent()).tick();
                            return new NoteRef(ui.part, voice, eventTick, hd.midi());
                        }
                    }
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 浏览 / 选择：播放位置

    /**
     * 鼠标处的播放位置：所在小节里、x 离鼠标最近的候选 tick；候选 = 该小节的各拍 ∪ 该小节里画出的所有元素
     * （所有谱表、所有旋律线的音符、休止、延音片段）的起点。不在谱表上时为 null。
     */
    Position positionAt(double mx, double my) {
        Hit h = hit(mx, my);
        if (h.kind() == Hit.Kind.NONE) return null;
        PageLayout l = layout();
        float x = (float) (mx - originX());
        int measure = h.kind() == Hit.Kind.HEAD ? measureAtX(l, h.system(), h.measure(), x) : h.measure();
        return new Position(snapPosition(l, h.system(), measure, x), h.staff());
    }

    int snapPosition(PageLayout l, int system, int measure, float x) {
        if (notated == null || notated.measures().isEmpty()) return l.tickAt(measure, x);
        NotatedMeasure m = measure(measure);
        int start = m.startTick(), end = m.endTick();
        int beat = Math.max(1, m.num() > 0 ? m.lengthTicks() / m.num() : m.lengthTicks());
        List<Integer> cands = new ArrayList<>();
        for (int t = start; t < end; t += beat) cands.add(t);
        for (NotatedStaff st : m.staves()) {
            for (NotatedVoice v : st.voices()) {
                for (Element e : v.elements()) {
                    if (e.tick() >= start && e.tick() < end) cands.add(e.tick());
                }
            }
        }
        int best = start;
        float bestD = Float.MAX_VALUE;
        for (int t : cands) {
            float d = Math.abs(l.xOfTick(system, t) - x);
            if (d < bestD) {
                bestD = d;
                best = t;
            }
        }
        return best;
    }

    /** 当前声部 staff 行谱表上在 tick 开始的音（所有旋律线；延音片段不算）。 */
    List<Integer> notesStartingAt(int staff, int tick) {
        layout();
        Set<Integer> out = new LinkedHashSet<>();
        if (notated == null || notated.measures().isEmpty()) return List.of();
        NotatedMeasure m = measure(layout.measureAtTick(tick));
        for (NotatedStaff st : m.staves()) {
            if (st.staff() != staff) continue;
            for (NotatedVoice v : st.voices()) {
                for (Element e : v.elements()) {
                    if (e.isRest() || e.tick() != tick || e.pieceIndex() != 0) continue;
                    for (Head hd : e.heads()) out.add(hd.midi());
                }
            }
        }
        return new ArrayList<>(out);
    }

    // ------------------------------------------------------------------ 选择：符头与框选

    /** 点到的符头（像素命中 {@code PageLayout.hitTest}）；不是符头为 null。 */
    NoteRef headUnder(double mx, double my) {
        Hit h = hit(mx, my);
        if (h.kind() != Hit.Kind.HEAD) return null;
        return new NoteRef(ui.part, h.voiceIndex(), h.eventTick(), h.midi());
    }

    /**
     * 与屏幕矩形相交的所有符头（当前声部、所有旋律线；跨小节的音的每一片都算）。
     * 事件第一片用排版给出的精确符头范围，延音片段按符头位置估算（宽 = 黑符头宽，高 = 1 个谱线间距）。
     */
    List<NoteRef> headsTouching(double x0, double y0, double x1, double y1) {
        PageLayout l = layout();
        float ax = (float) (Math.min(x0, x1) - originX()), bx = (float) (Math.max(x0, x1) - originX());
        float ay = (float) (Math.min(y0, y1) - originY()), by = (float) (Math.max(y0, y1) - originY());
        Set<NoteRef> out = new LinkedHashSet<>();
        if (notated == null) return List.of();
        Part p = displayScore().parts().get(ui.part);
        float s = l.params().staffSpace();
        float hw = Glyph.NOTEHEAD_BLACK.right() * s;
        for (NotatedMeasure m : notated.measures()) {
            int sys = l.systemOfMeasure(m.index());
            Rect sb = l.systemBounds(sys);
            if (sb.bottom() < ay || sb.y() > by) continue;
            for (NotatedStaff st : m.staves()) {
                for (NotatedVoice v : st.voices()) {
                    for (Element e : v.elements()) {
                        if (e.isRest() || e.sourceEvent() < 0) continue;
                        int eventTick = p.voices().get(v.voiceIndex()).events().get(e.sourceEvent()).tick();
                        for (Head hd : e.heads()) {
                            Rect r = e.pieceIndex() == 0
                                    ? l.headBounds(new HeadKey(v.voiceIndex(), eventTick, hd.midi())) : null;
                            if (r == null) {
                                float y = l.yOfPosition(sys, st.staff(), hd.staffPosition());
                                r = new Rect(l.xOfTick(sys, e.tick()), y - s / 2f, hw, s);
                            }
                            if (r.right() >= ax && r.x() <= bx && r.bottom() >= ay && r.y() <= by) {
                                out.add(new NoteRef(ui.part, v.voiceIndex(), eventTick, hd.midi()));
                            }
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** 某音在屏幕上的符头中心（测试与悬停用）；找不到时为 null。 */
    float[] headCenter(NoteRef ref) {
        Rect r = layout().headBounds(new HeadKey(ref.voice(), ref.tick(), ref.midi()));
        if (r == null) return null;
        return new float[]{originX() + r.centerX(), originY() + r.centerY()};
    }

    /** 某 tick、某谱表位置在屏幕上的点（点下去就会落在这个 tick 与位置上；测试用）。 */
    float[] pointFor(int tick, int staff, int position) {
        PageLayout l = layout();
        int sys = l.systemOfMeasure(l.measureAtTick(tick));
        float x = l.xOfTick(sys, tick);
        float y = l.yOfPosition(sys, staff, position);
        return new float[]{originX() + x, originY() + y};
    }

    /** 播放位置标记在屏幕上的位置：{x, 竖线上端 y, 竖线下端 y}（测试与截图用）。 */
    float[] markerGeometry() {
        PageLayout l = layout();
        int tick = ui.playPos;
        int sys = l.systemOfMeasure(l.measureAtTick(tick));
        float s = l.params().staffSpace();
        float x = originX() + l.xOfTick(sys, tick) + Glyph.NOTEHEAD_BLACK.right() * s / 2f;
        int lastStaff = displayScore().parts().get(Math.max(0, Math.min(displayScore().parts().size() - 1, ui.part)))
                .staffType().staffCount() - 1;
        float top = originY() + l.staffTop(sys, 0) - 1.5f * s;
        float bot = originY() + l.staffTop(sys, lastStaff) + 5.5f * s;
        return new float[]{x, top, bot};
    }

    // ------------------------------------------------------------------ 输入

    boolean mouseClicked(double mx, double my, int button) {
        if (!rect.contains(mx, my)) return false;
        switch (ui.mode) {
            case VIEW -> {
                if (button == 0) {
                    Position pos = positionAt(mx, my);
                    if (pos != null) {
                        ui.setPlayPos(pos.tick());
                        for (int midi : notesStartingAt(pos.staff(), pos.tick())) ui.sound(midi);
                    }
                }
            }
            case INSERT -> {
                Target t = targetAt(mx, my, button == 1);
                if (button == 1) {
                    if (t != null && t.head() != null) ui.removeNote(t.head());
                } else if (button == 0 && t != null) {
                    ui.place(t);
                }
            }
            case SELECT -> {
                if (button == 0) selectPress(mx, my);
            }
        }
        return true;
    }

    private void selectPress(double mx, double my) {
        cancelDrag();
        boolean additive = ui.ctrlDown || ui.shiftDown;
        NoteRef head = headUnder(mx, my);
        if (head != null) {
            if (additive) {
                ui.toggleSelected(head);
                if (ui.selection.contains(head)) ui.sound(head.midi());
                return;
            }
            dragAnchorWasSelected = ui.selection.contains(head);
            if (!dragAnchorWasSelected) ui.selectOnly(head);
            ui.sound(head.midi());
            dragAnchor = head;
            dragRefs = List.copyOf(ui.selection);
            dragStartScore = ui.session.score();
            dragStartX = mx;
            dragStartY = my;
            dragSteps = 0;
            dragMoved = false;
            dragPreview = null;
            dragPreviewRefs = null;
            return;
        }
        boxActive = true;
        boxMoved = false;
        boxAdditive = additive;
        boxX0 = boxX1 = mx;
        boxY0 = boxY1 = my;
        boxBase = additive ? List.copyOf(ui.selection) : List.of();
    }

    boolean mouseDragged(double mx, double my, int button) {
        if (button != 0) return dragging();
        if (dragAnchor != null) {
            if (Math.abs(mx - dragStartX) > CLICK_SLOP || Math.abs(my - dragStartY) > CLICK_SLOP) dragMoved = true;
            float half = layoutSpace > 0 ? layoutSpace / 2f : STAFF_SPACE / 2f;
            int steps = (int) Math.round((dragStartY - my) / half);
            if (steps == dragSteps) return true;
            if (steps == 0) {
                dragSteps = 0;
                dragPreview = null;
                dragPreviewRefs = null;
                ui.setSelection(dragRefs);
                ui.sound(dragAnchor.midi());
                return true;
            }
            try {
                GroupOps.MovedAll m = GroupOps.moveDiatonic(dragStartScore, dragRefs, steps);
                int anchorMidi = ScoreOps.moveDiatonic(dragStartScore, dragAnchor, steps).ref().midi();
                int prevMidi = dragSteps == 0 ? dragAnchor.midi()
                        : ScoreOps.moveDiatonic(dragStartScore, dragAnchor, dragSteps).ref().midi();
                dragSteps = steps;
                dragPreview = m.score();
                dragPreviewRefs = m.refs();
                ui.setSelection(m.refs());
                if (anchorMidi != prevMidi) ui.sound(anchorMidi);
            } catch (EditException e) {
                // 有音超出范围：停在上一个合法位置
            }
            return true;
        }
        if (boxActive) {
            boxX1 = mx;
            boxY1 = my;
            if (Math.abs(boxX1 - boxX0) > CLICK_SLOP || Math.abs(boxY1 - boxY0) > CLICK_SLOP) boxMoved = true;
            if (boxMoved) {
                Set<NoteRef> sel = new LinkedHashSet<>(boxBase);
                sel.addAll(headsTouching(boxX0, boxY0, boxX1, boxY1));
                ui.setSelection(sel);
            }
            return true;
        }
        return false;
    }

    boolean mouseReleased(double mx, double my, int button) {
        if (button != 0) return false;
        if (dragAnchor != null) {
            Score preview = dragPreview;
            List<NoteRef> refs = dragPreviewRefs, before = dragRefs;
            NoteRef anchor = dragAnchor;
            boolean moved = dragMoved, wasSelected = dragAnchorWasSelected;
            clearDragState();
            if (preview != null) ui.commitGroupDrag(preview, before, refs);
            else if (!moved && wasSelected) ui.selectOnly(anchor);
            return true;
        }
        if (boxActive) {
            boolean moved = boxMoved, additive = boxAdditive;
            double x = boxX0, y = boxY0;
            boxActive = false;
            boxMoved = false;
            boxBase = List.of();
            if (!moved && !additive) {
                // 空白处单击：取消选中，点在谱表上时移动播放位置
                ui.clearSelection();
                Position pos = positionAt(x, y);
                if (pos != null) ui.setPlayPos(pos.tick());
            }
            return true;
        }
        return false;
    }

    private void clearDragState() {
        dragAnchor = null;
        dragRefs = null;
        dragStartScore = null;
        dragPreview = null;
        dragPreviewRefs = null;
        dragSteps = 0;
        dragMoved = false;
    }

    /** 取消拖动与框选（拖动中被取消时恢复拖动前的选中）。 */
    void cancelDrag() {
        if (dragAnchor != null && dragPreview != null && dragRefs != null) ui.setSelection(dragRefs);
        clearDragState();
        boxActive = false;
        boxMoved = false;
        boxBase = List.of();
    }

    boolean mouseScrolled(double mx, double my, double delta) {
        if (!rect.contains(mx, my)) return false;
        if (ui.mode == EditorMode.SELECT && !dragging()) {
            NoteRef head = headUnder(mx, my);
            if (head != null && ui.selection.contains(head)) {
                ui.moveSelectionChromatic(delta > 0 ? 1 : -1);
                return true;
            }
        }
        setScroll(scroll - (float) (delta * WHEEL_STEP));
        return true;
    }

    /** 让 tick 所在的行留在可见范围内（播放中、Home）。 */
    void follow(float tick) {
        Rect b = systemAt(tick);
        if (!fullyVisible(b)) setScroll(b.y());
    }

    /** tick 所在的行是不是还在眼前：行的正中间落在可见范围内（比谱面还高的行也算得上）。 */
    boolean showing(float tick) {
        Rect b = systemAt(tick);
        float mid = (b.y() + b.bottom()) / 2 + PAD_TOP;
        return mid >= scroll && mid <= scroll + rect.h();
    }

    /** 两个 tick 是不是落在同一行。 */
    boolean sameSystem(float a, float b) {
        PageLayout l = layout();
        return l.systemOfMeasure(l.measureAtTick((int) a)) == l.systemOfMeasure(l.measureAtTick((int) b));
    }

    /** tick 所在那一行的范围（排版坐标）。 */
    private Rect systemAt(float tick) {
        PageLayout l = layout();
        return l.systemBounds(l.systemOfMeasure(l.measureAtTick((int) tick)));
    }

    private boolean fullyVisible(Rect system) {
        float top = system.y() + PAD_TOP, bottom = system.bottom() + PAD_TOP;
        return top >= scroll && bottom <= scroll + rect.h();
    }

    // ------------------------------------------------------------------ 绘制

    void draw(ScoreCanvas c, int mx, int my, Target target, float playhead) {
        if (rect.isEmpty()) return;
        c.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), UiTheme.PAPER);
        PageLayout l = layout();
        Set<HeadKey> selected = new HashSet<>();
        for (NoteRef r : ui.selection) {
            if (r.part() == ui.part) selected.add(new HeadKey(r.voice(), r.tick(), r.midi()));
        }
        Ghost ghost = null;
        if (target != null && !ui.restMode) {
            ghost = new Ghost(target.staff(), target.tick(), target.position(),
                    new NotatedValue(ui.durType, ui.dotted ? 1 : 0), target.shown());
        }
        drawnGhost = ghost;
        RenderState st = new RenderState(UiTheme.PAPER_THEME, selected, ghost, playhead);
        c.pushClip(rect.x(), rect.y(), rect.w(), rect.h());
        drawMarker(c, l);
        drawLastPlaced(c);
        l.draw(c, originX(), originY(), rect.y(), rect.bottom(), st);
        if (target != null && ui.restMode) drawRestGhost(c, l, target);
        if (boxVisible()) drawBox(c);
        c.popClip();
        // 滚动条
        float max = maxScroll();
        if (max > 0) {
            int trackH = rect.h() - 2;
            int thumbH = Math.max(8, (int) (trackH * rect.h() / (l.height() + PAD_TOP)));
            int thumbY = rect.y() + 1 + (int) ((trackH - thumbH) * scroll / max);
            c.fill(rect.right() - SCROLLBAR_W, thumbY, rect.right() - 1, thumbY + thumbH, UiTheme.SCROLLBAR_PAPER);
        }
    }

    /** 播放位置：一条竖线贯穿该行的谱表（画在符号下面，不挡符头），上端一个朝下的小三角。 */
    private void drawMarker(ScoreCanvas c, PageLayout l) {
        float[] g = markerGeometry();
        float s = l.params().staffSpace();
        if (g[2] < rect.y() || g[1] - 1.2f * s > rect.bottom()) return;
        float w = Math.max(1f / pixelScale, Math.round(0.35f * s * pixelScale) / pixelScale);
        c.rect(g[0] - w / 2f, g[1], w, g[2] - g[1], UiTheme.MARKER);
        float tw = 0.8f * s, th = 1.2f * s;
        Gfx.triangle(c, g[0] - tw, g[1] - th, g[0] + tw, g[1] - th, g[0], g[1], UiTheme.MARKER);
    }

    /** 插入模式下"刚放下的音"在屏幕上的标记矩形（符头范围四周各放宽 0.35 S）；没有或不可调时为 null。 */
    float[] lastPlacedMark() {
        NoteRef ref = ui.lastPlaced;
        if (ui.mode != EditorMode.INSERT || ref == null || ref.part() != ui.part || dragPreview != null) return null;
        Rect r = layout().headBounds(new HeadKey(ref.voice(), ref.tick(), ref.midi()));
        if (r == null) return null;
        float pad = 0.35f * layoutSpace;
        return new float[]{originX() + r.x() - pad, originY() + r.y() - pad, r.w() + 2 * pad, r.h() + 2 * pad};
    }

    /**
     * 插入模式"刚放下的音"（↑↓ 调的那个）：符头底下一块淡琥珀色衬底加细边框，画在符号下面（不改符头颜色）。
     * {@code lastPlaced} 一清掉（再放一个音、换模式、换声部、撤销后找不到）标记就消失。
     */
    private void drawLastPlaced(ScoreCanvas c) {
        float[] m = lastPlacedMark();
        if (m == null) return;
        float x = m[0], y = m[1], w = m[2], h = m[3];
        c.rect(x, y, w, h, UiTheme.LAST_PLACED_FILL);
        float t = 1f / pixelScale;
        c.rect(x, y, w, t, UiTheme.LAST_PLACED_EDGE);
        c.rect(x, y + h - t, w, t, UiTheme.LAST_PLACED_EDGE);
        c.rect(x, y, t, h, UiTheme.LAST_PLACED_EDGE);
        c.rect(x + w - t, y, t, h, UiTheme.LAST_PLACED_EDGE);
    }

    private void drawBox(ScoreCanvas c) {
        float x0 = (float) Math.min(boxX0, boxX1), x1 = (float) Math.max(boxX0, boxX1);
        float y0 = (float) Math.min(boxY0, boxY1), y1 = (float) Math.max(boxY0, boxY1);
        c.rect(x0, y0, x1 - x0, y1 - y0, UiTheme.SELECT_BOX_FILL);
        float t = 1f / pixelScale;
        c.rect(x0, y0, x1 - x0, t, UiTheme.SELECT_BOX_EDGE);
        c.rect(x0, y1 - t, x1 - x0, t, UiTheme.SELECT_BOX_EDGE);
        c.rect(x0, y0, t, y1 - y0, UiTheme.SELECT_BOX_EDGE);
        c.rect(x1 - t, y0, t, y1 - y0, UiTheme.SELECT_BOX_EDGE);
    }

    private void drawRestGhost(ScoreCanvas c, PageLayout l, Target t) {
        float s = layoutSpace;
        Glyph g = switch (ui.durType) {
            case NotatedValue.WHOLE -> Glyph.REST_WHOLE;
            case NotatedValue.HALF -> Glyph.REST_HALF;
            case NotatedValue.QUARTER -> Glyph.REST_QUARTER;
            case NotatedValue.EIGHTH -> Glyph.REST_8TH;
            case NotatedValue.SIXTEENTH -> Glyph.REST_16TH;
            default -> Glyph.REST_32ND;
        };
        float x = originX() + l.xOfTick(t.system(), t.tick());
        float y = originY() + l.yOfPosition(t.system(), t.staff(), ui.durType == NotatedValue.WHOLE ? 6 : 4);
        int col = UiTheme.PAPER_THEME.ghost();
        c.glyph(g, x, y, s, col);
        if (ui.dotted) {
            c.glyph(Glyph.AUGMENTATION_DOT, x + (g.right() + 0.4f) * s,
                    originY() + l.yOfPosition(t.system(), t.staff(), 5), s, col);
        }
    }

    /** 预览音符旁的提示框位置参考点（屏幕坐标）。 */
    float[] targetPoint(Target t) {
        PageLayout l = layout();
        return new float[]{originX() + l.xOfTick(t.system(), t.tick()),
                originY() + l.yOfPosition(t.system(), t.staff(), t.position())};
    }
}
