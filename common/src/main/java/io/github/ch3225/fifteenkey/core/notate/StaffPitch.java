package io.github.ch3225.fifteenkey.core.notate;

import io.github.ch3225.fifteenkey.core.score.Spelling;
import io.github.ch3225.fifteenkey.core.sheet.KeySignature;

/**
 * 谱表位置 ↔ 音高（供鼠标输入和排版）。谱表位置：0 = 最下线，4 = 中间线，每格 +1（见 {@link Clef}）。
 * MIDI 60 = 中央 C = C4；八度号按拼写的字母算（B♯3 = MIDI 60，C♭4 = MIDI 59）。
 */
public final class StaffPitch {
    private static final int[] STEP_PC = {0, 2, 4, 5, 7, 9, 11};
    private static final String LETTERS = "CDEFGAB";

    private StaffPitch() {
    }

    /** 全局自然音级序号（八度 × 7 + 字母）。 */
    public static int diatonicStep(Spelling spelling, int midi) {
        int octave = Math.floorDiv(midi - spelling.alter(), 12) - 1;
        return octave * 7 + spelling.step();
    }

    /** 该拼写的音在此谱号下的谱表位置。 */
    public static int positionOf(Spelling spelling, int midi, Clef clef) {
        return diatonicStep(spelling, midi) - clef.bottomLineStep();
    }

    /** 某位置（线/间）上的字母，升降按调号（G 大调的 F 线 → ♯F）。 */
    public static Spelling spellingAt(int staffPosition, Clef clef, int fifths) {
        int step = Math.floorMod(staffPosition + clef.bottomLineStep(), 7);
        return new Spelling(step, new KeySignature(fifths).alterOf(step));
    }

    /** 某位置按调号取的音高（可能超出 0..127，由调用方截断）。 */
    public static int midiAt(int staffPosition, Clef clef, int fifths) {
        return midiOf(staffPosition, clef, spellingAt(staffPosition, clef, fifths).alter());
    }

    /** 某位置配指定升降（-2..2，例如工具栏的 ♯ ♭ ♮）的音高。 */
    public static int midiOf(int staffPosition, Clef clef, int alter) {
        int d = staffPosition + clef.bottomLineStep();
        int octave = Math.floorDiv(d, 7);
        int step = Math.floorMod(d, 7);
        return (octave + 1) * 12 + STEP_PC[step] + alter;
    }

    /**
     * 音名文字：变音记号在前，如 "E5"、"♯F4"、"♭B3"、"𝄪C4"、"𝄫E4"；本位不写记号。
     * spelling 为 null 时按 C 大调自动拼写。
     */
    public static String name(int midi, Spelling spelling) {
        Spelling s = spelling != null ? spelling : Spelling.auto(midi, 0);
        String acc = switch (s.alter()) {
            case 2 -> "𝄪";
            case 1 -> "♯";
            case -1 -> "♭";
            case -2 -> "𝄫";
            default -> "";
        };
        int octave = Math.floorDiv(midi - s.alter(), 12) - 1;
        return acc + LETTERS.charAt(s.step()) + octave;
    }
}
