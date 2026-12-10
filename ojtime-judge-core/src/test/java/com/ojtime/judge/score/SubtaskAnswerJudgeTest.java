package com.ojtime.judge.score;

import com.ojtime.judge.answer.AnswerJudge;
import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.JudgeResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 提交答案题（{@link AnswerJudge}）子任务计分集成测试（阶段66）：
 * 验证分组计分路径与「按测试点给分」默认路径各自正确，且未配置子任务时行为不变。
 */
class SubtaskAnswerJudgeTest {

    @Test
    void subtasks_sumGroups_totalIsSum() {
        // 3 个 case，显式每点 [10,20,30]；A[1,2] 满分 40、B[3] 满分 60
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 40, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 60, "sum", null, List.of(3)));
        // 单答案 "b" 命中点 2 → 点2 得 20，点1/3 得 0 → A=20，B=0
        JudgeResult r = AnswerJudge.judgeFiles(List.of("a", "b", "c"), List.of("b"), null,
                List.of(10, 20, 30), 100, subtasks);
        assertEquals(20, r.getScore());
        assertEquals(100, r.getMaxScore());
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(20, r.getSubtaskResults().get(0).getScore());
        assertEquals(0, r.getSubtaskResults().get(1).getScore());
    }

    @Test
    void subtasks_ifDependency_hitWhenPredecessorFull() {
        List<SubtaskConfig> subtasks = List.of(
                new SubtaskConfig("A", 40, "sum", null, List.of(1, 2)),
                new SubtaskConfig("B", 60, "sum", List.of("A"), List.of(3)));
        // 多答案文件 "a","b","c" 覆盖全部点（每点 [20,20,60]）→ A[1,2]=40 满分 → B 计分 → 100
        JudgeResult r = AnswerJudge.judgeFiles(List.of("a", "b", "c"), List.of("a", "b", "c"), null,
                List.of(20, 20, 60), 100, subtasks);
        assertEquals(100, r.getScore());
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(40, r.getSubtaskResults().get(0).getScore());
        assertEquals(60, r.getSubtaskResults().get(1).getScore());
    }

    @Test
    void noSubtasks_stage62BehaviorUnchanged() {
        JudgeResult r = AnswerJudge.judgeFiles(List.of("a", "b", "c"), List.of("b"), null,
                List.of(10, 20, 30), 100, null);
        assertEquals(20, r.getScore());
        assertEquals(60, r.getMaxScore());
        assertTrue(r.getSubtaskResults().isEmpty());
    }
}
