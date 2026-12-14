package com.ojtime.judge.model;

import com.ojtime.judge.enums.JudgeStatus;

/**
 * 单个测试点的判题结果。
 */
public class CaseResult {

    /** 测试点序号，从 1 开始 */
    private int caseIdx;

    /** 该测试点状态（AC/WA/TLE/MLE/RE 等终态） */
    private JudgeStatus status;

    /** 该点耗时，单位毫秒 */
    private int timeMs;

    /** 该点内存峰值，单位 KB */
    private int memoryKb;

    /** 附加信息（如 RE 的退出码、TLE 的超时说明等） */
    private String message;

    /**
     * 该测试点所属子任务 id（阶段66，未分组为 null）。
     *
     * <p>由汇总阶段按子任务配置回填（每个测试点最多归属一个子任务）；未配置子任务时为 null。</p>
     */
    private String subtaskId;

    /**
     * 该测试点的满分（按题目总分分配或显式设置的每点分值）。
     *
     * <p>由汇总阶段（{@code IsolateSandbox#aggregate}）按
     * {@code CaseScoreAllocator} 规则回填；过程态/未分配时为 0。</p>
     */
    private int maxScore;

    /**
     * 该测试点实际得分：AC 得 {@link #maxScore}，其余状态得 0（默认规则）。
     *
     * <p>由汇总阶段回填。</p>
     */
    private int score;

    /** checker 提供的逐点百分比得分，取值范围 0 到 100。 */
    private Integer checkerScorePercent;

    public CaseResult() {
    }

    public CaseResult(int caseIdx, JudgeStatus status, int timeMs, int memoryKb, String message) {
        this.caseIdx = caseIdx;
        this.status = status;
        this.timeMs = timeMs;
        this.memoryKb = memoryKb;
        this.message = message;
    }

    public int getCaseIdx() {
        return caseIdx;
    }

    public void setCaseIdx(int caseIdx) {
        this.caseIdx = caseIdx;
    }

    public JudgeStatus getStatus() {
        return status;
    }

    public void setStatus(JudgeStatus status) {
        this.status = status;
    }

    public int getTimeMs() {
        return timeMs;
    }

    public void setTimeMs(int timeMs) {
        this.timeMs = timeMs;
    }

    public int getMemoryKb() {
        return memoryKb;
    }

    public void setMemoryKb(int memoryKb) {
        this.memoryKb = memoryKb;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getSubtaskId() {
        return subtaskId;
    }

    public void setSubtaskId(String subtaskId) {
        this.subtaskId = subtaskId;
    }

    public int getMaxScore() {
        return maxScore;
    }

    public void setMaxScore(int maxScore) {
        this.maxScore = maxScore;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public Integer getCheckerScorePercent() {
        return checkerScorePercent;
    }

    public void setCheckerScorePercent(Integer checkerScorePercent) {
        this.checkerScorePercent = checkerScorePercent == null ? null
                : Math.max(0, Math.min(100, checkerScorePercent));
    }
}
