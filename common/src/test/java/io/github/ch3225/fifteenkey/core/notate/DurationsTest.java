package io.github.ch3225.fifteenkey.core.notate;

import static io.github.ch3225.fifteenkey.core.notate.NotateTesting.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.ch3225.fifteenkey.core.score.NotatedValue;
import io.github.ch3225.fifteenkey.core.score.TimeSigMap;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 片段写成 "起点+时长(类型[.][W])"：类型 0 全 1 二分 2 四分 3 八分 4 十六分 5 三十二分 6 六十四分。 */
class DurationsTest {
    private static final TimeSigMap C = TimeSigMap.COMMON;

    private static String note(int a, int b, TimeSigMap ts) {
        List<Durations.Piece> ps = Durations.splitNote(a, b, ts);
        assertPiecesTile(ps, a, b);
        return describe(ps);
    }

    private static String rest(int a, int b, TimeSigMap ts) {
        List<Durations.Piece> ps = Durations.splitRest(a, b, ts);
        assertPiecesTile(ps, a, b);
        return describe(ps);
    }

    @Test
    void valueLookup() {
        assertEquals(new NotatedValue(2, 1), Durations.valueOf(720));
        assertEquals(new NotatedValue(6, 0), Durations.valueOf(30));
        assertNull(Durations.valueOf(1200));
        assertEquals(new NotatedValue(1, 0), Durations.valueAtMost(1200));
        assertEquals(new NotatedValue(6, 0), Durations.valueAtMost(5));
    }

    @Test
    void insideABeat() {
        assertEquals("0+240(3)", note(0, 240, C));
        assertEquals("240+240(3)", note(240, 480, C));
        assertEquals("120+360(3.)", note(120, 480, C));
        assertEquals("0+720(2.)", note(0, 720, C));
    }

    @Test
    void syncopationAcrossBeatThree() {
        assertEquals("480+480(2) 960+480(2)", note(480, 1440, C));
        assertEquals("240+480(2)", note(240, 720, C)); // 八分-四分-八分
        assertEquals("240+720(2.) 960+960(1)", note(240, 1920, C));
        assertEquals("0+1440(1.)", note(0, 1440, C)); // 从第一拍起的附点二分可以跨中部
        assertEquals("0+1920(0)", note(0, 1920, C));
        assertEquals("120+360(3.) 480+240(3)", note(120, 720, C)); // 十六分位置起不能跨拍
    }

    @Test
    void acrossBarlines() {
        assertEquals("1440+480(2) 1920+480(2)", note(1440, 2400, C));
        assertEquals("960+960(1) 1920+1920(0) 3840+1920(0) 5760+480(2)", note(960, 3 * BAR + 480, C));
        assertEquals("0+1920(0) 1920+1920(0) 3840+1920(0) 5760+1920(0) 7680+1920(0)", note(0, 5 * BAR, C));
    }

    @Test
    void threeFour() {
        TimeSigMap ts = meter(3, 4);
        assertEquals("480+960(1)", note(480, 1440, ts));
        assertEquals("0+1440(1.)", note(0, 1440, ts));
        assertEquals("0+960(1) 960+240(3)", note(0, 1200, ts));
    }

    @Test
    void sixEight() {
        TimeSigMap ts = meter(6, 8);
        assertEquals("0+720(2.) 720+240(3)", note(0, 960, ts));
        assertEquals("240+480(2)", note(240, 720, ts));
        assertEquals("480+240(3) 720+240(3)", note(480, 960, ts));
        assertEquals("0+1440(1.)", note(0, 1440, ts));
    }

    @Test
    void fiveFour() {
        TimeSigMap ts = meter(5, 4);
        assertEquals("0+1440(1.) 1440+960(1)", note(0, 2400, ts));
        assertEquals("0+2400(0W)", rest(0, 2400, ts));
    }

    @Test
    void shortValues() {
        assertEquals("0+60(5)", note(0, 60, C));
        assertEquals("0+30(6)", note(0, 30, C));
        assertEquals("0+90(5.)", note(0, 90, C));
        assertEquals("60+180(4.) 240+240(3)", note(60, 480, C));
    }

    @Test
    void offGridLengthsNeverLoseTime() {
        assertEquals("0+490(2)", note(0, 490, C)); // 多出的 10 tick 由最后一片吸收
        assertEquals("0+480(2) 480+20(6)", note(0, 500, C));
        assertEquals("0+120(4) 120+40(6)", note(0, 160, C));
        // 未标连音的三连音长度：取整到 150..330 后按规则拆（这类数据应带 Tuplet 才好看）
        assertEquals("160+80(5.) 240+80(5.)", note(160, 320, C));
        assertEquals("0+10(6)", note(0, 10, C));
        assertEquals("1910+10(6) 1920+5(6)", note(1910, 1925, C));
    }

    @Test
    void rests() {
        assertEquals("0+1920(0W)", rest(0, 1920, C));
        assertEquals("0+1440(0W)", rest(0, 1440, meter(3, 4)));
        assertEquals("0+960(0W)", rest(0, 960, meter(2, 4)));
        assertEquals("480+480(2) 960+960(1)", rest(480, 1920, C));
        assertEquals("0+960(1)", rest(0, 960, C));
        assertEquals("0+480(2) 480+480(2)", rest(0, 960, meter(3, 4)));
        assertEquals("240+240(3) 480+480(2) 960+960(1)", rest(240, 1920, C));
        assertEquals("120+120(4) 240+240(3)", rest(120, 480, C));
        assertEquals("240+240(3) 480+240(3)", rest(240, 720, meter(6, 8)));
        assertEquals("720+720(2.)", rest(720, 1440, meter(6, 8)));
        assertEquals("0+1440(1.)", rest(0, 1440, meter(12, 8)));
        assertEquals("960+960(1) 1920+1920(0W) 3840+1920(0W)", rest(960, 3 * BAR, C));
    }

    @Test
    void meterChangeMidway() {
        TimeSigMap ts = new TimeSigMap(List.of(new TimeSigMap.Change(0, 4, 4), new TimeSigMap.Change(1, 3, 4)));
        assertEquals("960+960(1) 1920+1440(1.)", note(960, 1920 + 1440, ts));
        assertEquals("1920+1440(0W)", rest(1920, 3360, ts));
    }

    @Test
    void rejectsEmptyRange() {
        assertThrows(IllegalArgumentException.class, () -> Durations.splitNote(10, 10, C));
    }
}
