package io.github.ch3225.fifteenkey.core.score;

import java.util.List;
import java.util.Objects;

/**
 * 新乐谱（纯数据，与 Minecraft 无关）。时间单位为 tick，{@link #PPQ} tick = 一个四分音符。
 *
 * <p>约定：
 * <ul>
 *   <li>各记录的构造器只做空值检查和列表拷贝；取值范围与跨字段一致性由 {@link #validate()} 统一报告。
 *       例外：{@link TempoMap}、{@link TimeSigMap}、{@link KeySigMap} 要做计算，构造时即校验。</li>
 *   <li>休止是隐式的：旋律线里没有事件覆盖的时间就是休止，记谱层负责补休止符。
 *       {@link RestEvent} 只在需要显式指定休止（如第二旋律线的可见休止）时使用。</li>
 *   <li>速度、拍号、调号全曲共用；力度记号、渐强渐弱属于各 {@link Part}。</li>
 * </ul>
 *
 * @param meta     元数据
 * @param tempo    速度表
 * @param timeSigs 拍号表
 * @param keySigs  调号表
 * @param parts    声部（每个声部 = 一件乐器）
 */
public record Score(ScoreMeta meta, TempoMap tempo, TimeSigMap timeSigs, KeySigMap keySigs, List<Part> parts) {
    /** 每个四分音符的 tick 数；可被 2/3/4/5/6/8 整除，三连音、五连音可精确表示。 */
    public static final int PPQ = 480;

    public Score {
        Objects.requireNonNull(meta, "meta");
        Objects.requireNonNull(tempo, "tempo");
        Objects.requireNonNull(timeSigs, "timeSigs");
        Objects.requireNonNull(keySigs, "keySigs");
        parts = List.copyOf(parts);
    }

    /**
     * 弱起小节长度（tick）；0 = 没有。tick 0 是弱起小节的起点，第一个整小节从这个 tick 开始
     * （存在拍号表里，见 {@link TimeSigMap}）。
     */
    public int pickupTicks() {
        return timeSigs.pickupTicks();
    }

    /** 所有事件的最大结束 tick（空谱为 0）。 */
    public int endTick() {
        int end = 0;
        for (Part p : parts) {
            for (Voice v : p.voices()) {
                end = Math.max(end, v.endTick());
            }
        }
        return end;
    }

    /**
     * 播放到哪里算完（tick）：最后一个事件所在小节的末尾，空谱为 0。
     * 单曲循环时下一遍从小节线接上，拍子才不会断；后面没写东西的空小节不算。播放、循环、进度条都用这一个定义。
     */
    public int playEndTick() {
        int end = endTick();
        return end == 0 ? 0 : timeSigs.measureStartTick(timeSigs.measureAt(end - 1) + 1);
    }

    /**
     * 是不是同一首曲子：速度、拍号和每个声部的音都一样。标题、作者、版本、调号、声部名和声部的默认乐器不同没关系
     * ——从创造栏拿两次同一首预置曲，会得到两份 id 不同、内容相同的总谱。
     */
    public boolean sameMusic(Score other) {
        if (this == other) {
            return true;
        }
        if (parts.size() != other.parts.size() || !timeSigs.equals(other.timeSigs) || !tempo.equals(other.tempo)) {
            return false;
        }
        for (int i = 0; i < parts.size(); i++) {
            if (!parts.get(i).voices().equals(other.parts.get(i).voices())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 检查数据问题：事件重叠/未排序、非正时长、音高或力度越界、和弦内重复音、
     * 谱表编号与谱表类型不符、每行谱表超过 4 条旋律线、悬空延音线、拼写与音高不符、
     * 记谱提示与时长不符、非法连音/渐强渐弱等。
     *
     * @return 问题描述（英文诊断文本）；空列表表示合法
     */
    public List<String> validate() {
        return ScoreValidator.validate(this);
    }
}
