package io.github.ch3225.fifteenkey.core.stage;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 琴台右侧的齿轮和拍子灯（决策 #41）：拍子从哪来、齿轮转多快、灯怎么亮。 */
class StageGearTest {
    private static final long MS = 1_000_000L;

    private static StageNotes notes(Score score) {
        int[] instruments = new int[score.parts().size()];
        for (int i = 0; i < instruments.length; i++) {
            instruments[i] = score.parts().get(i).defaultInstrument();
        }
        StageNotes notes = new StageNotes(instruments.length);
        notes.setScore(score, instruments);
        return notes;
    }

    @Test
    void beatIsUnknownWithoutAScoreAndBeforeTheStart() {
        StageNotes empty = new StageNotes(3);
        assertEquals(-1, empty.beat());
        assertEquals(0, empty.beatsPerSecond());
        StageNotes notes = notes(PresetScores.get("twinkle"));
        notes.setTick(0); // 预备拍期间一直是 0
        assertEquals(-1, notes.beat());
        assertTrue(notes.beatsPerSecond() > 0);
    }

    @Test
    void beatUsesTheUnitOfTheTimeSignature() {
        Score score = PresetScores.get("silent_night"); // 6/8：一拍是一个八分音符
        TimeSigMap.Change sig = score.timeSigs().changeAtTick(0);
        assertEquals(8, sig.den());
        int eighth = Score.PPQ / 2;
        StageNotes notes = notes(score);
        notes.setTick(eighth);
        assertEquals(1, notes.beat(), 1e-9);
        notes.setTick(sig.measureTicks() + eighth / 2.0);
        assertEquals(0.5, notes.beat(), 1e-9);
        assertEquals(score.tempo().bpmAt(0) / 60 * 2, notes.beatsPerSecond(), 1e-9);
    }

    @Test
    void pickupBarIsAlignedToTheEndOfAFullBar() {
        Score score = PresetScores.get("auld_lang_syne"); // 4/4，弱起一拍
        assertEquals(Score.PPQ, score.pickupTicks());
        StageNotes notes = notes(score);
        notes.setTick(Score.PPQ / 2.0);
        assertEquals(3.5, notes.beat(), 1e-9); // 弱起的那一拍是整小节里的第四拍
        notes.setTick(2 * Score.PPQ);
        assertEquals(1, notes.beat(), 1e-9); // 第一个整小节的第二拍
    }

    @Test
    void gearTurnsOneToothPerBeatAndCoastsToAStop() {
        StageView view = new StageView();
        long now = 1_000 * MS;
        double beats = 0;
        double turned = 0;
        double last = 0;
        // 每秒 2 拍：先转 5 秒到稳定，再数 4 秒（8 拍）转了多少
        for (int frame = 0; frame < 900; frame++) {
            view.update(now, true, 0, beats % 4, 2, false);
            if (frame >= 500) {
                turned += (view.gear() - last + 2 * Math.PI) % (2 * Math.PI);
            }
            last = view.gear();
            now += 10 * MS;
            beats += 0.02;
        }
        assertEquals(8 * Math.PI / 4, turned, 0.02);
        for (int frame = 0; frame < 600; frame++) {
            view.update(now, false, -1, -1, 0, false);
            now += 10 * MS;
        }
        double stopped = view.gear();
        view.update(now + 10 * MS, false, -1, -1, 0, false);
        assertEquals(stopped, view.gear(), 1e-6);
    }

    @Test
    void lampFollowsTheBeat() {
        StageView view = new StageView();
        long now = 1_000 * MS;
        view.update(now, false, -1, -1, 0, false);
        assertEquals(0f, view.lamp());
        view.update(now += 10 * MS, true, 0, 0, 2, false); // 重拍：最亮，发白
        assertEquals(1, view.lamp(), 1e-6);
        assertEquals(1, view.lampHot(), 1e-6);
        view.update(now += 10 * MS, true, 0, 1, 2, false); // 别的拍子：暗一点，不发白
        assertEquals(0.86, view.lamp(), 1e-6);
        assertEquals(0f, view.lampHot());
        view.update(now += 10 * MS, true, 0, 1.9, 2, false); // 两拍之间留一点底光
        assertEquals(0.3, view.lamp(), 1e-6);
        view.update(now += 10 * MS, true, 0, -1, 2, false); // 预备拍：只有底光
        assertEquals(0.3, view.lamp(), 1e-6);
        view.update(now + 10 * MS, false, -1, -1, 0, false); // 停了（暂停、手动停止）：灭
        assertEquals(0f, view.lamp());
    }

    @Test
    void lampBlinksThreeTimesWhenThePieceEnds() {
        StageView view = new StageView();
        long start = 1_000 * MS;
        view.update(start, false, -1, -1, 0, true);
        assertEquals(1, view.lamp(), 1e-6);
        assertEquals(1, view.lampHot(), 1e-6);
        view.update(start + 200 * MS, false, -1, -1, 0, true);
        assertEquals(0, view.lamp(), 1e-6);
        view.update(start + 300 * MS, false, -1, -1, 0, true);
        assertEquals(1, view.lamp(), 1e-6);
        view.update(start + 450 * MS, false, -1, -1, 0, true);
        assertEquals(0, view.lamp(), 1e-6);
        view.update(start + 600 * MS, false, -1, -1, 0, false); // 红石信号已经停了，闪烁照样走完
        assertEquals(1, view.lamp(), 1e-6);
        view.update(start + 1100 * MS, false, -1, -1, 0, false); // 第三下亮完（0.65 秒）用 0.9 秒暗下去
        assertEquals(0.25, view.lamp(), 1e-6);
        view.update(start + 1600 * MS, false, -1, -1, 0, false);
        assertEquals(0f, view.lamp());
        view.update(start + 1700 * MS, false, -1, -1, 0, false);
        assertEquals(0f, view.lamp());
    }
}
