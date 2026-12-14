package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.CaseResult;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.score.CaseScoreAllocator;
import com.ojtime.judge.score.SubtaskConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 汇总阶段（{@code IsolateSandbox#aggregate}）子任务计分测试（阶段66）。
 *
 * <p>不依赖 isolate 沙箱（直接调用包内可见的静态 aggregate）：验证</p>
 * <ul>
 *   <li>未配置子任务时与阶段62「按测试点给分」<b>完全一致</b>；</li>
 *   <li>配置子任务时题目得分 = Σ 各已计分子任务得分，满分 = Σ 各子任务满分。</li>
 * </ul>
 */
class IsolateSandboxAggregateTest {

    private static CaseResult c(int idx, JudgeStatus st) {
        return new CaseResult(idx, st, 0, 0, null);
    }

    @Test
    void noSubtasks_matchesStage62Default() {
        // 3 点、总分 100 → [33,33,34]；AC,WA,AC → 33 + 34 = 67
        int[] scores = CaseScoreAllocator.allocate(100, 3);
        List<CaseResult> cases = List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.WA), c(3, JudgeStatus.AC));
        JudgeResult r = IsolateSandbox.aggregate(cases, scores, null);
        assertEquals(67, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(33, r.getCases().get(0).getScore());
        assertEquals(0, r.getCases().get(1).getScore());
        assertEquals(34, r.getCases().get(2).getScore());
        assertTrue(r.getSubtaskResults().isEmpty());
    }

    @Test
    void emptySubtasks_behavesLikeNoConfig() {
        int[] scores = CaseScoreAllocator.allocate(100, 2);
        List<CaseResult> cases = List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.AC));
        JudgeResult withNull = IsolateSandbox.aggregate(List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.AC)),
                scores, null);
        JudgeResult withEmpty = IsolateSandbox.aggregate(cases, scores, List.of());
        assertEquals(withNull.getScore(), withEmpty.getScore());
        assertEquals(withNull.getMaxScore(), withEmpty.getMaxScore());
        assertEquals(100, withEmpty.getScore());
    }

    @Test
    void checkerPartialScore_isAppliedBeforeSubtaskAggregation() {
        int[] scores = {20, 30, 50};
        CaseResult first = c(1, JudgeStatus.WA);
        first.setCheckerScorePercent(50);
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 50, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 50, "min", null, List.of(3)));

        JudgeResult result = IsolateSandbox.aggregate(
                List.of(first, c(2, JudgeStatus.AC), c(3, JudgeStatus.AC)), scores, subtasks);

        assertEquals(10, result.getCases().get(0).getScore());
        assertEquals(40, result.getSubtaskResults().get(0).getScore());
        assertEquals(90, result.getScore());
        assertEquals(100, result.getMaxScore());
    }

    @Test
    void withSubtasks_ifDependencyBlocksDownstream() {
        // 每点显式 [30,30,40]，A[1,2] 满分 60、B[3] 满分 40 依赖 A
        int[] scores = {30, 30, 40};
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 60, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 40, "sum", List.of("A"), List.of(3)));
        // 点1 AC(30) 点2 WA(0) → A=30（未满分）→ B 得 0；默认规则下本题本应 30+40=70
        JudgeResult r = IsolateSandbox.aggregate(
                List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.WA), c(3, JudgeStatus.AC)), scores, subtasks);
        assertEquals(30, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(2, r.getSubtaskResults().size());
        assertEquals(30, r.getSubtaskResults().get(0).getScore());
        assertEquals(0, r.getSubtaskResults().get(1).getScore());
        // 逐点明细仍保留各点自身得分/满分
        assertEquals(30, r.getCases().get(0).getScore());
        assertEquals(40, r.getCases().get(2).getScore());
    }

    @Test
    void withSubtasks_allPredecessorsFull_downstreamScores() {
        int[] scores = {30, 30, 40};
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 60, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 40, "sum", List.of("A"), List.of(3)));
        JudgeResult r = IsolateSandbox.aggregate(
                List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.AC), c(3, JudgeStatus.AC)), scores, subtasks);
        assertEquals(100, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(JudgeStatus.AC, r.getStatus());
    }

    @Test
    void subtasksMaxScore_isSumOfSubtaskScores() {
        // 子任务满分之和 (20+30+50=100) 与题目总分无关，仅由子任务 score 决定
        int[] scores = CaseScoreAllocator.allocate(100, 6);
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 20, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 30, "min", null, List.of(3, 4)),
                new SubtaskConfig("C", 50, "max", null, List.of(5, 6)));
        JudgeResult r = IsolateSandbox.aggregate(
                List.of(c(1, JudgeStatus.AC), c(2, JudgeStatus.AC), c(3, JudgeStatus.AC), c(4, JudgeStatus.WA),
                        c(5, JudgeStatus.WA), c(6, JudgeStatus.AC)), scores, subtasks);
        // caseScores=[16,16,17,17,17,17]
        // A: 16+16=32 cap 20 → 20；B: min(17,0)=0；C: max(0,17)=17
        assertEquals(20, r.getSubtaskResults().get(0).getScore());
        assertEquals(0, r.getSubtaskResults().get(1).getScore());
        assertEquals(17, r.getSubtaskResults().get(2).getScore());
        assertEquals(37, r.getScore());
        assertEquals(100, r.getMaxScore());
    }
}
