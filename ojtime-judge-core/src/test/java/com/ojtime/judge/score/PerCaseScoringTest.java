package com.ojtime.judge.score;

import com.ojtime.judge.answer.AnswerJudge;
import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.CaseResult;
import com.ojtime.judge.model.JudgeResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 「按测试点给分」计分单元测试（以提交答案题 {@link AnswerJudge} 为被测路径，
 * 与编译题共用同一套 {@link CaseScoreAllocator} 规则）：
 * 验证 AC 得该点满分、其余 0、整题得分 = Σ 各点得分、满分 = Σ 各点满分。
 */
class PerCaseScoringTest {

    @Test
    void allPass_scoreEqualsTotal() {
        JudgeResult r = AnswerJudge.judgeFiles(List.of("42", "42", "42"), List.of("42"), null, null, 100);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(100, r.getScore());
        assertEquals(100, r.getMaxScore());
        for (CaseResult c : r.getCases()) {
            assertEquals(c.getMaxScore(), c.getScore());
        }
    }

    @Test
    void partialPass_earnedIsSumOfPassedCaseScores() {
        // 3 点、总分 100 → [33,33,34]；命中点 1 与点 3 → 33 + 34 = 67
        JudgeResult r = AnswerJudge.judgeFiles(List.of("7", "8", "7"), List.of("7"), null, null, 100);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(67, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(0, r.getCases().get(1).getScore());
        assertEquals(r.getCases().get(1).getMaxScore(), 33);
        assertEquals(34, r.getCases().get(2).getMaxScore());
        assertEquals(34, r.getCases().get(2).getScore());
    }

    @Test
    void explicitCaseScores_overrideTotalAllocation() {
        // 显式每点分数 [10,20,30]（总和 60，可与总分不同）；仅点 2（"b"）命中 → 得 20
        JudgeResult r = AnswerJudge.judgeFiles(List.of("a", "b", "c"), List.of("b"), null,
                List.of(10, 20, 30), 100);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(20, r.getScore());
        assertEquals(60, r.getMaxScore());
        assertEquals(10, r.getCases().get(0).getMaxScore());
        assertEquals(0, r.getCases().get(0).getScore());
        assertEquals(20, r.getCases().get(1).getScore());
    }

    @Test
    void explicitCaseScores_partialPass_earnedMatchesHitCase() {
        // 显式 [40,60]；单文件 "a" 仅命中点 1 → 得 40
        JudgeResult r = AnswerJudge.judgeFiles(List.of("a", "b"), List.of("a"), null,
                List.of(40, 60), 100);
        assertEquals(40, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    @Test
    void totalZero_allCasesZero() {
        JudgeResult r = AnswerJudge.judgeFiles(List.of("x", "y"), List.of("x"), null, null, 0);
        assertEquals(0, r.getScore());
        assertEquals(0, r.getMaxScore());
        for (CaseResult c : r.getCases()) {
            assertEquals(0, c.getMaxScore());
        }
    }
}
