package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.List;

/** 测试辅助：构造乐谱并把排版结果转成紧凑字符串。 */
final class TestSheets {
    private TestSheets() {
    }

    /** 由 {pitch, time, length} 三元组构造乐谱。 */
    static SheetData sheet(int hl, int[]... notes) {
        List<SheetNote> list = new ArrayList<>();
        for (int[] n : notes) list.add(new SheetNote(n[0], n[1], n[2], 64));
        return new SheetData(list, 10, hl);
    }

    static SheetData sheet(int[]... notes) {
        return sheet(12, notes);
    }

    /** 1 slot = 1 个十六分的网格。 */
    static RhythmGrid grid16(TimeSignature ts) {
        return new RhythmGrid(4, ts);
    }

    static String code(Duration d) {
        String b = switch (d.base()) {
            case WHOLE -> "w";
            case HALF -> "h";
            case QUARTER -> "q";
            case EIGHTH -> "e";
            case SIXTEENTH -> "s";
        };
        return d.dotted() ? b + "." : b;
    }

    /** 例如 "rh rq q~ | q rq rh"：r 前缀为休止，R 为整小节休止，~ 为连到下一个。 */
    static String describe(List<Measure> measures) {
        StringBuilder sb = new StringBuilder();
        for (Measure m : measures) {
            if (sb.length() > 0) sb.append(" | ");
            List<String> parts = new ArrayList<>();
            for (Event e : m.events()) {
                if (e instanceof RestEvent r) {
                    parts.add(r.wholeBarRest() ? "R" : "r" + code(r.duration()));
                } else {
                    NoteEvent n = (NoteEvent) e;
                    parts.add(code(n.duration()) + (n.tieToNext() ? "~" : ""));
                }
            }
            sb.append(String.join(" ", parts));
        }
        return sb.toString();
    }

    static String layout(TimeSignature ts, int[]... notes) {
        return describe(MeasureLayout.layout(sheet(notes), grid16(ts)));
    }
}
