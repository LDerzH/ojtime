package com.ojtime.judge.model;

import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.score.SubtaskScorer;

import java.util.ArrayList;
import java.util.List;

/**
 * 整题判题结果汇总。
 */
public class JudgeResult {

    /** 整题汇总状态：全 AC 才 AC，否则取最坏（CE 直接 CE） */
    private JudgeStatus status;

    /** 得分：按测试点给分（Σ 通过的测试点分数），不再是「全过才满分」 */
    private int score;

    /** 满分（Σ 各测试点满分；默认规则下 = 题目总分）。未分配时为 0。 */
    private int maxScore;

    /** 所有测试点中最大耗时，单位毫秒 */
    private int timeMs;

    /** 所有测试点中最大内存，单位 KB */
    private int memoryKb;

    /** 编译错误信息（CE 时非空） */
    private String compilerMessage;

    /** 逐测试点结果明细 */
    private List<CaseResult> cases = new ArrayList<>();

    /**
     * 子任务计分明细（阶段66，可选）。仅在题目配置了子任务时非空；
     * 为空表示未配置子任务、按阶段62 的「按测试点给分」默认逻辑。
     */
    private List<SubtaskScorer.SubtaskScore> subtaskResults = new ArrayList<>();

    public JudgeResult() {
    }

    public JudgeResult(JudgeStatus status, int score, int timeMs, int memoryKb,
                       String compilerMessage, List<CaseResult> cases) {
        this.status = status;
        this.score = score;
        this.timeMs = timeMs;
        this.memoryKb = memoryKb;
        this.compilerMessage = compilerMessage;
        this.cases = cases == null ? new ArrayList<>() : cases;
    }

    public JudgeStatus getStatus() {
        return status;
    }

    public void setStatus(JudgeStatus status) {
        this.status = status;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public int getMaxScore() {
        return maxScore;
    }

    public void setMaxScore(int maxScore) {
        this.maxScore = maxScore;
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

    public String getCompilerMessage() {
        return compilerMessage;
    }

    public void setCompilerMessage(String compilerMessage) {
        this.compilerMessage = compilerMessage;
    }

    public List<CaseResult> getCases() {
        return cases;
    }

    public void setCases(List<CaseResult> cases) {
        this.cases = cases;
    }

    public List<SubtaskScorer.SubtaskScore> getSubtaskResults() {
        return subtaskResults;
    }

    public void setSubtaskResults(List<SubtaskScorer.SubtaskScore> subtaskResults) {
        this.subtaskResults = subtaskResults == null ? new ArrayList<>() : subtaskResults;
    }
}
