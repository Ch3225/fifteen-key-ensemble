package io.github.ch3225.fifteenkey.core.sheet;

import java.util.ArrayList;
import java.util.List;

/**
 * 连梁分组（五线谱的符杠与简谱的减时线共用）。
 * <p>规则：同一拍内（单拍子按四分拍，6/8 按附点四分拍）连续的八分/十六分音符（含附点八分）
 * 连为一组；休止符、四分及更长音符、跨拍音符都会打断。只有 1 个音的组不连梁（返回 -1）。
 */
public final class Beaming {
    private Beaming() {
    }

    /** 计算每个事件的组号（0 起，按出现顺序编号），不连梁为 -1。 */
    public static List<Integer> beamGroups(List<Event> events, TimeSignature ts) {
        int n = events.size();
        int beat = ts.beatSixteenths();
        int[] raw = new int[n];
        int group = -1;
        int prevBeat = Integer.MIN_VALUE;
        boolean prevBeamable = false;
        for (int i = 0; i < n; i++) {
            Event e = events.get(i);
            int b = e.start() / beat;
            boolean beamable = e instanceof NoteEvent && e.duration().base().isFlagged()
                    && (e.start() + e.length() - 1) / beat == b;
            if (!beamable) {
                raw[i] = -1;
            } else {
                if (!(prevBeamable && prevBeat == b)) group++;
                raw[i] = group;
            }
            prevBeamable = beamable;
            prevBeat = b;
        }
        // 去掉单音组并重新编号
        int[] size = new int[group + 1];
        for (int g : raw) if (g >= 0) size[g]++;
        int[] remap = new int[group + 1];
        int next = 0;
        for (int g = 0; g <= group; g++) remap[g] = size[g] >= 2 ? next++ : -1;
        List<Integer> out = new ArrayList<>(n);
        for (int g : raw) out.add(g >= 0 ? remap[g] : -1);
        return out;
    }
}
