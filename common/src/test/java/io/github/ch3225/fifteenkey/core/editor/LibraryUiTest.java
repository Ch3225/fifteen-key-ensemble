package io.github.ch3225.fifteenkey.core.editor;

import io.github.ch3225.fifteenkey.core.edit.ScoreOps;
import io.github.ch3225.fifteenkey.core.score.Score;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 编辑器里的“曲库”和“署名”（决策 #47、#48）：按钮什么时候有、署名前本地先挡什么、更新和另出一版、取出、拿掉。 */
class LibraryUiTest {
    static final UUID A = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    static LibraryView.Entry entry(UUID id, String title, int rev, int parts) {
        return new LibraryView.Entry(id, title, rev, parts, true);
    }

    /** 没署名、不能更新的状态，曲库里是这些曲子。 */
    static LibraryView view(LibraryView.Entry... pieces) {
        return new LibraryView(true, false, "", null, "", 20, List.of(pieces));
    }

    static final class Driver {
        final UiFixtures.FakeHost host = new UiFixtures.FakeHost();
        final UiFixtures.FakeClock clock = new UiFixtures.FakeClock();
        final UiFixtures.MeasuringCanvas canvas;
        final ScoreEditorUi ui;

        Driver(Score s, LibraryView v) {
            this(s, v, 640, 360);
        }

        Driver(Score s, LibraryView v, int w, int h) {
            canvas = new UiFixtures.MeasuringCanvas(w, h, 1f);
            host.library = v;
            ui = new ScoreEditorUi(s, host, clock);
            ui.resize(w, h);
            frame();
        }

        void frame() {
            ui.render(canvas, -1, -1);
        }

        void click(UiRect r) {
            assertFalse(r.isEmpty());
            ui.mouseClicked(r.x() + r.w() / 2f, r.y() + r.h() / 2f, 0);
            ui.mouseReleased(r.x() + r.w() / 2f, r.y() + r.h() / 2f, 0);
            frame();
        }

        String status() {
            return ui.status.active(clock.getAsLong()) ? ui.status.key() : null;
        }

        List<String> libraryCalls() {
            List<String> out = new ArrayList<>();
            for (String c : host.calls) {
                if (c.startsWith("sign") || c.startsWith("take") || c.startsWith("remove") || c.equals("save")) out.add(c);
            }
            return out;
        }
    }

    static final String K = "fifteen_key_ensemble.editor.";

    @Test
    void noButtonsUntilTheShellKnowsTheLibrary() {
        Driver d = new Driver(UiFixtures.twinkle(), LibraryView.UNKNOWN);
        assertTrue(d.ui.bottom.sign.rect.isEmpty());
        assertTrue(d.ui.bottom.library.rect.isEmpty());
        d.host.library = view();
        d.frame();
        assertFalse(d.ui.bottom.sign.rect.isEmpty());
        assertFalse(d.ui.bottom.library.rect.isEmpty());
        // 从右到左：保存、署名、曲库，互不重叠，都在下方栏里
        UiRect save = d.ui.bottom.save.rect, sign = d.ui.bottom.sign.rect, lib = d.ui.bottom.library.rect;
        assertTrue(lib.right() <= sign.x() && sign.right() <= save.x());
        assertTrue(lib.x() >= d.ui.bottom.rect.x());
        assertEquals(0, d.canvas.outOfWindow);
        assertTrue(d.ui.bottom.library.label.endsWith(" 0/20"));
    }

    @Test
    void signingANewPieceSendsTheScore() {
        Driver d = new Driver(UiFixtures.twinkle(), view(entry(A, "别的曲子", 1, 1)));
        d.click(d.ui.bottom.sign.rect);
        assertTrue(d.libraryCalls().equals(List.of("sign new")));
        assertTrue(d.host.saved.get(0).equals(d.ui.session.score()));
        assertTrue(d.ui.savePending);
        assertTrue((K + "signing").equals(d.status()));
        // 等结果的时候不能再点
        assertFalse(d.ui.bottom.sign.enabled);
        d.ui.onSaveResult(true, 1, K + "signed");
        assertFalse(d.ui.savePending);
        assertTrue((K + "signed").equals(d.status()));
    }

    @Test
    void localChecksStopHopelessRequests() {
        // 没有音
        Driver empty = new Driver(EditorDefaults.blankScore(), view());
        empty.click(empty.ui.bottom.sign.rect);
        assertTrue((K + "sign.error.empty").equals(empty.status()));
        // 没有标题：提示并把光标放进标题框
        Driver untitled = new Driver(ScoreOps.setTitle(UiFixtures.twinkle(), "  "), view());
        untitled.click(untitled.ui.bottom.sign.rect);
        assertTrue((K + "sign.error.no_title").equals(untitled.status()));
        assertTrue(untitled.ui.side.titleField.focused());
        // 重名（不分大小写、不管两头空格）
        Driver dup = new Driver(ScoreOps.setTitle(UiFixtures.twinkle(), "Song"), view(entry(A, " song", 2, 1)));
        dup.click(dup.ui.bottom.sign.rect);
        assertTrue((K + "sign.error.name_taken").equals(dup.status()));
        // 满了
        LibraryView.Entry[] twenty = new LibraryView.Entry[20];
        for (int i = 0; i < 20; i++) twenty[i] = entry(UUID.randomUUID(), "曲 " + i, 1, 1);
        Driver full = new Driver(UiFixtures.twinkle(), view(twenty));
        full.click(full.ui.bottom.sign.rect);
        assertTrue((K + "sign.error.full").equals(full.status()));
        for (Driver d : List.of(empty, untitled, dup, full)) {
            assertEquals(0, d.libraryCalls().size());
            assertFalse(d.ui.savePending);
        }
    }

    @Test
    void aSignedScoreHasNothingToSignUntilItIsEdited() {
        LibraryView signed = new LibraryView(true, true, "Alex", A, "小星星", 20, List.of(entry(A, "小星星", 2, 1)));
        Driver d = new Driver(UiFixtures.twinkle(), signed);
        assertFalse(d.ui.bottom.sign.enabled);
        assertTrue(d.ui.signedUnchanged());
        assertTrue(d.ui.bottom.sign.label.equals(d.canvas.translate(K + "sign.done")));
        assertTrue(d.ui.bottom.sign.tooltip.contains("Alex"));
        d.click(d.ui.bottom.sign.rect);
        assertEquals(0, d.libraryCalls().size());
        // 改了标题以后可以署名，而且先问“更新 / 另出一版”
        d.ui.setTitle("小星星变奏");
        d.frame();
        assertTrue(d.ui.bottom.sign.enabled);
        d.click(d.ui.bottom.sign.rect);
        assertTrue(d.ui.dropdown() != null);
        assertEquals(2, d.ui.dropdown().items.size());
        assertTrue(d.ui.dropdown().items.get(0).contains("小星星"));
        assertEquals(0, d.libraryCalls().size());
        d.click(d.ui.dropdown().rowRect(0));
        assertTrue(d.libraryCalls().equals(List.of("sign update")));
        assertTrue(d.ui.dropdown() == null);
    }

    @Test
    void updateMayKeepItsOwnNameButANewPieceMayNot() {
        // 从自己曲库里的《小星星》改出来的草稿，标题没动
        LibraryView v = new LibraryView(true, false, "", A, "小星星", 20, List.of(entry(A, "小星星", 2, 1), entry(B, "欢乐颂", 1, 2)));
        Driver d = new Driver(UiFixtures.twinkle(), v);
        d.click(d.ui.bottom.sign.rect);
        d.click(d.ui.dropdown().rowRect(1)); // 另出一版：和原来那首重名
        assertTrue((K + "sign.error.name_taken").equals(d.status()));
        assertEquals(0, d.libraryCalls().size());
        d.ui.keyPressed(Keys.ESCAPE, 0, 0); // 标题框拿到了焦点，先退出来
        d.frame();
        d.click(d.ui.bottom.sign.rect);
        d.click(d.ui.dropdown().rowRect(0)); // 更新：名字不变可以
        assertTrue(d.libraryCalls().equals(List.of("sign update")));
        // 更新时改成另一首的名字不行
        Driver other = new Driver(ScoreOps.setTitle(UiFixtures.twinkle(), "欢乐颂"), v);
        other.click(other.ui.bottom.sign.rect);
        other.click(other.ui.dropdown().rowRect(0));
        assertTrue((K + "sign.error.name_taken").equals(other.status()));
        assertEquals(0, other.libraryCalls().size());
    }

    @Test
    void takingNeedsABlankUnsignedScore() {
        LibraryView v = view(entry(A, "小星星", 2, 1), entry(B, "欢乐颂", 1, 2));
        Driver blank = new Driver(EditorDefaults.blankScore(), v);
        assertTrue(blank.ui.canTake());
        blank.click(blank.ui.bottom.library.rect);
        assertTrue(blank.ui.libraryOpen());
        LibraryPopup p = blank.ui.libraryPopup();
        assertEquals(2, p.rows().size());
        // 弹出层在下方栏上面、窗口里面
        assertTrue(p.popup().bottom() <= blank.ui.bottom.rect.y());
        assertTrue(p.popup().x() >= 0 && p.popup().right() <= 640 && p.popup().y() >= 0);
        blank.click(p.rowRect(1));
        assertTrue(blank.libraryCalls().equals(List.of("take " + B)));
        assertFalse(blank.ui.libraryOpen());
        // 界面被换掉时不再保存这份空白内容（即使动过标题）
        blank.ui.setTitle("随手写的");
        blank.ui.onClose();
        assertTrue(blank.libraryCalls().equals(List.of("take " + B)));

        // 写了东西的不能取：列表还能看，点了只有提示
        Driver written = new Driver(UiFixtures.twinkle(), v);
        assertFalse(written.ui.canTake());
        written.click(written.ui.bottom.library.rect);
        written.click(written.ui.libraryPopup().rowRect(0));
        assertTrue((K + "library.error.not_blank").equals(written.status()));
        assertTrue(written.ui.libraryOpen());
        assertEquals(0, written.libraryCalls().size());
        // 点列表外面关掉
        written.click(written.ui.paper.rect);
        assertFalse(written.ui.libraryOpen());
        assertEquals(0, written.canvas.outOfWindow);
    }

    @Test
    void aRefusedTakeKeepsTheDraft() {
        Driver d = new Driver(EditorDefaults.blankScore(), view(entry(A, "小星星", 2, 1)));
        d.click(d.ui.bottom.library.rect);
        d.click(d.ui.libraryPopup().rowRect(0));
        d.ui.onSaveResult(false, -1, K + "library.error.missing");
        assertTrue((K + "library.error.missing").equals(d.status()));
        d.ui.setTitle("还要留着");
        d.ui.onClose();
        assertTrue(d.libraryCalls().equals(List.of("take " + A, "save")));
    }

    @Test
    void removingTakesTwoClicksWithinThreeSeconds() {
        LibraryView v = view(entry(A, "小星星", 2, 1), entry(B, "欢乐颂", 1, 2));
        Driver d = new Driver(UiFixtures.twinkle(), v);
        d.click(d.ui.bottom.library.rect);
        LibraryPopup p = d.ui.libraryPopup();
        d.click(p.removeRect(0));
        assertTrue(p.armed(A));
        assertTrue((K + "library.remove_confirm").equals(d.status()));
        assertEquals(0, d.libraryCalls().size());
        // 过了 3 秒就不算了
        d.clock.advanceMillis(3100);
        assertFalse(p.armed(A));
        d.click(p.removeRect(0));
        assertEquals(0, d.libraryCalls().size());
        // 点了一首的 × 再点另一首的：不会误删
        d.click(p.removeRect(1));
        assertEquals(0, d.libraryCalls().size());
        d.click(p.removeRect(1));
        assertTrue(d.libraryCalls().equals(List.of("remove " + B)));
        assertTrue(d.ui.libraryOpen());
        // 服务端发来新的曲库，列表跟着变，并且说一声
        assertFalse((K + "library.removed").equals(d.status()));
        d.host.library = view(entry(A, "小星星", 2, 1));
        d.frame();
        assertEquals(1, p.rows().size());
        assertTrue((K + "library.removed").equals(d.status()));
        assertTrue(d.ui.bottom.library.label.endsWith(" 1/20"));
        d.ui.keyPressed(Keys.ESCAPE, 0, 0);
        assertFalse(d.ui.libraryOpen());
    }

    @Test
    void savedButNotSignedIsShownAsAWarning() {
        Driver d = new Driver(UiFixtures.twinkle(), view());
        d.ui.setTitle("新曲");
        d.click(d.ui.bottom.sign.rect);
        // 服务端：改动存下来了，但署名没成
        d.ui.onSaveResult(true, 4, K + "sign.error.full");
        assertFalse(d.ui.session.isDirty());
        assertTrue((K + "sign.error.full").equals(d.status()));
        assertTrue(d.ui.status.level() == StatusLine.Level.WARN);
        // 普通的保存成功还是绿色
        d.ui.setTitle("新曲 2");
        d.ui.requestSave();
        d.ui.onSaveResult(true, 5, "");
        assertTrue(d.ui.status.level() == StatusLine.Level.OK);
    }

    @Test
    void aLongLibraryScrollsAndStaysInTheWindow() {
        LibraryView.Entry[] many = new LibraryView.Entry[20];
        for (int i = 0; i < 20; i++) many[i] = entry(UUID.randomUUID(), "很长很长很长很长很长很长很长的标题 " + i, i + 1, 3);
        // 普通大小的窗口里一屏能看到大半；弹出层夹在工具栏和下方栏之间
        Driver big = new Driver(EditorDefaults.blankScore(), view(many));
        big.click(big.ui.bottom.library.rect);
        assertTrue(big.ui.libraryPopup().visibleRows() >= 15);
        assertTrue(big.ui.libraryPopup().popup().y() >= big.ui.toolbar.rect.bottom());
        assertTrue(big.ui.libraryPopup().popup().bottom() <= big.ui.bottom.rect.y());
        // 最小的窗口里要滚动
        Driver d = new Driver(EditorDefaults.blankScore(), view(many), 427, 240);
        d.click(d.ui.bottom.library.rect);
        LibraryPopup p = d.ui.libraryPopup();
        assertTrue(p.visibleRows() < 20);
        assertTrue(p.popup().y() >= d.ui.toolbar.rect.bottom() && p.popup().right() <= 427
                && p.popup().bottom() <= d.ui.bottom.rect.y());
        assertTrue(p.rowRect(19).isEmpty());
        d.ui.mouseScrolled(p.popup().x() + 5, p.popup().y() + 5, -1);
        for (int i = 0; i < 30; i++) d.ui.mouseScrolled(p.popup().x() + 5, p.popup().y() + 5, -1);
        d.frame();
        assertFalse(p.rowRect(19).isEmpty());
        assertTrue(p.rowRect(0).isEmpty());
        d.click(p.rowRect(19));
        assertTrue(d.libraryCalls().equals(List.of("take " + many[19].id())));
        assertEquals(0, d.canvas.outOfWindow);
    }
}
