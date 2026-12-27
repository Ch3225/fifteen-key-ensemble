package io.github.ch3225.fifteenkey.core.editor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 编辑器预览播放的播放控制（决策 #12）：暂停 / 继续 / 停止 / 整曲循环，用假宿主和假时钟驱动。 */
class EditorTransportTest {
    private static ScoreEditorUiTest.Driver driver() {
        return new ScoreEditorUiTest.Driver(UiFixtures.twinkle());
    }

    @Test
    void pauseKeepsPositionAndResumeContinues() {
        var d = driver();
        d.click(d.ui.bottom.play.rect);
        assertTrue(d.ui.playback.playing());
        d.advance(1500);
        float before = d.ui.playback.playheadTick(d.clock.t);
        assertTrue(before > 0);
        d.click(d.ui.bottom.pause.rect);
        assertFalse(d.ui.playback.playing());
        assertTrue(d.ui.playback.paused());
        assertEquals("alloff", d.host.calls.get(d.host.calls.size() - 1), "暂停时声音停掉");
        d.advance(5000);
        assertEquals(before, d.ui.playback.playheadTick(d.clock.t), 0.01f, "暂停时位置不动");
        d.host.calls.clear();
        d.click(d.ui.bottom.play.rect);
        assertTrue(d.ui.playback.playing());
        assertFalse(d.ui.playback.paused());
        d.advance(1000);
        assertTrue(d.ui.playback.playheadTick(d.clock.t) > before, "继续后往前走");
        assertFalse(d.host.ons().isEmpty(), "继续后后面的音照常响");
    }

    @Test
    void stopWhilePausedClearsPause() {
        var d = driver();
        d.click(d.ui.bottom.play.rect);
        d.advance(800);
        d.click(d.ui.bottom.pause.rect);
        d.click(d.ui.bottom.stop.rect);
        assertFalse(d.ui.playback.paused());
        assertFalse(d.ui.playback.playing());
        d.host.calls.clear();
        d.click(d.ui.bottom.play.rect);
        assertTrue(d.ui.playback.playing());
        assertFalse(d.host.ons().isEmpty(), "停止后再播放从播放位置（开头）重新开始");
    }

    @Test
    void buttonStatesFollowTransport() {
        var d = driver();
        assertTrue(d.ui.bottom.play.enabled);
        assertFalse(d.ui.bottom.pause.enabled);
        assertFalse(d.ui.bottom.stop.enabled);
        d.click(d.ui.bottom.play.rect);
        assertFalse(d.ui.bottom.play.enabled);
        assertTrue(d.ui.bottom.pause.enabled);
        assertTrue(d.ui.bottom.stop.enabled);
        d.click(d.ui.bottom.pause.rect);
        assertTrue(d.ui.bottom.play.enabled);
        assertFalse(d.ui.bottom.pause.enabled);
        assertTrue(d.ui.bottom.stop.enabled, "暂停中也能停止");
    }

    @Test
    void loopRestartsWholePieceInsteadOfStopping() {
        var d = driver();
        d.click(d.ui.bottom.loop.rect);
        assertTrue(d.ui.playback.loop());
        assertTrue(d.ui.bottom.loop.selected);
        d.click(d.ui.bottom.play.rect);
        d.advance(60_000);
        assertTrue(d.ui.playback.playing(), "循环开：播完不停");
        assertTrue(d.ui.playback.pass() >= 1, "已经进入后面的遍数: " + d.ui.playback.pass());
        d.click(d.ui.bottom.loop.rect);
        assertFalse(d.ui.playback.loop());
        d.advance(120_000);
        assertFalse(d.ui.playback.playing(), "循环关：放完这一遍就停");
    }

    @Test
    void editingWhilePausedClearsPause() {
        var d = driver().mode(EditorMode.INSERT);
        d.click(d.ui.bottom.play.rect);
        d.advance(500);
        d.click(d.ui.bottom.pause.rect);
        assertTrue(d.ui.playback.paused());
        d.clickStaff(9 * UiFixtures.W, 0, 2);
        assertFalse(d.ui.playback.paused(), "改了谱子，暂停的位置作废");
        assertFalse(d.ui.playback.playing());
    }

    @Test
    void spaceStopsWhenPlayingAndResumesWhenPaused() {
        var d = driver();
        d.key(Keys.SPACE);
        assertTrue(d.ui.playback.playing());
        d.advance(500);
        d.click(d.ui.bottom.pause.rect);
        d.key(Keys.SPACE);
        assertTrue(d.ui.playback.playing(), "暂停中按空格 = 继续");
        d.key(Keys.SPACE);
        assertFalse(d.ui.playback.playing(), "播放中按空格 = 停止");
        assertFalse(d.ui.playback.paused());
    }
}
