package com.ojtime.judge.score;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 子任务计分单元测试（阶段66）：sum/min/max、if 依赖、成环、默认回退。
 */
class SubtaskScorerTest {

    private static SubtaskConfig st(String id, int score, String type, List<String> deps, List<Integer> cases) {
        return new SubtaskConfig(id, score, type, deps, cases);
    }

    @Test
    void emptyConfig_returnsEmpty() {
        assertTrue(SubtaskScorer.compute(null, Map.of()).isEmpty());
        assertTrue(SubtaskScorer.compute(List.of(), Map.of()).isEmpty());
    }

    @Test
    void sumType_allPass_scoresFull() {
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1, 2));
        SubtaskConfig b = st("B", 70, "sum", null, List.of(3, 4));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b),
                Map.of(1, 10, 2, 20, 3, 30, 4, 40));
        assertEquals(30, r.get(0).getScore());
        assertEquals(70, r.get(1).getScore());
        assertEquals(100, r.get(0).getScore() + r.get(1).getScore());
    }

    @Test
    void sumType_partial_passSumCapped() {
        // 组内点得分 10 + 0 = 10，封顶 30
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1, 2));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a), Map.of(1, 10, 2, 0));
        assertEquals(10, r.get(0).getScore());
        assertEquals(30, r.get(0).getMaxScore());
    }

    @Test
    void sumType_overFull_cappedAtScore() {
        // 组内点得分 40 + 40 = 80 > 30 → 封顶 30
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1, 2));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a), Map.of(1, 40, 2, 40));
        assertEquals(30, r.get(0).getScore());
    }

    @Test
    void minType_takesLowestCaseScore() {
        SubtaskConfig a = st("A", 50, "min", null, List.of(1, 2));
        // 有任一点 0 → 组得 0
        assertEquals(0, SubtaskScorer.compute(List.of(a), Map.of(1, 25, 2, 0)).get(0).getScore());
        // 全 AC → 取最低点
        assertEquals(25, SubtaskScorer.compute(List.of(a), Map.of(1, 25, 2, 30)).get(0).getScore());
    }

    @Test
    void maxType_takesHighestCaseScore() {
        SubtaskConfig a = st("A", 50, "max", null, List.of(1, 2));
        assertEquals(30, SubtaskScorer.compute(List.of(a), Map.of(1, 25, 2, 30)).get(0).getScore());
        assertEquals(25, SubtaskScorer.compute(List.of(a), Map.of(1, 25, 2, 0)).get(0).getScore());
        assertEquals(0, SubtaskScorer.compute(List.of(a), Map.of(1, 0, 2, 0)).get(0).getScore());
    }

    @Test
    void ifDependency_allPredecessorsFull_eligible() {
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1));
        SubtaskConfig b = st("B", 70, "sum", List.of("A"), List.of(2));
        // A 满分 → B 计分
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b), Map.of(1, 30, 2, 70));
        assertTrue(r.get(1).isEligible());
        assertEquals(70, r.get(1).getScore());
        assertEquals(100, r.get(0).getScore() + r.get(1).getScore());
    }

    @Test
    void ifDependency_predecessorPartial_dependentScoresZero() {
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1));
        SubtaskConfig b = st("B", 70, "sum", List.of("A"), List.of(2));
        // A 只拿到 10（未满分） → B 得 0，即使 B 自己的点全过
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b), Map.of(1, 10, 2, 70));
        assertFalse(r.get(1).isEligible());
        assertEquals(0, r.get(1).getScore());
        assertEquals(70, r.get(1).getMaxScore());
    }

    @Test
    void ifDependency_orderIndependent_dependentDeclaredFirst() {
        // B 声明在 A 之前，但 B 依赖 A：拓扑排序后先算 A
        SubtaskConfig b = st("B", 70, "sum", List.of("A"), List.of(2));
        SubtaskConfig a = st("A", 30, "sum", null, List.of(1));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(b, a), Map.of(1, 30, 2, 70));
        // 返回顺序与输入一致：r[0]=B, r[1]=A
        assertEquals("B", r.get(0).getId());
        assertEquals(70, r.get(0).getScore());
        assertEquals(30, r.get(1).getScore());
    }

    @Test
    void ifDependency_chain_layered() {
        // C 依赖 B，B 依赖 A：A 不满分 → B、C 都 0
        SubtaskConfig a = st("A", 10, "sum", null, List.of(1));
        SubtaskConfig b = st("B", 20, "sum", List.of("A"), List.of(2));
        SubtaskConfig c = st("C", 70, "sum", List.of("B"), List.of(3));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b, c), Map.of(1, 10, 2, 20, 3, 70));
        assertEquals(10, r.get(0).getScore());
        assertEquals(20, r.get(1).getScore());
        assertEquals(70, r.get(2).getScore());
        // A 只有 5 分 → 全部下游 0
        List<SubtaskScorer.SubtaskScore> r2 = SubtaskScorer.compute(List.of(a, b, c), Map.of(1, 5, 2, 20, 3, 70));
        assertEquals(5, r2.get(0).getScore());
        assertEquals(0, r2.get(1).getScore());
        assertEquals(0, r2.get(2).getScore());
    }

    @Test
    void ifDependency_unknownDep_treatedUnsatisfied() {
        SubtaskConfig b = st("B", 70, "sum", List.of("NOPE"), List.of(2));
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(b), Map.of(2, 70));
        assertFalse(r.get(0).isEligible());
        assertEquals(0, r.get(0).getScore());
    }

    @Test
    void cycleDetected() {
        SubtaskConfig a = st("A", 10, "sum", List.of("B"), List.of(1));
        SubtaskConfig b = st("B", 10, "sum", List.of("A"), List.of(2));
        assertTrue(SubtaskScorer.hasCycle(List.of(a, b)));
        // 成环时两者都因依赖无法满足而得 0（不崩）
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b), Map.of(1, 10, 2, 10));
        assertEquals(0, r.get(0).getScore());
        assertEquals(0, r.get(1).getScore());
    }

    @Test
    void acyclic_notDetected() {
        SubtaskConfig a = st("A", 10, "sum", null, List.of(1));
        SubtaskConfig b = st("B", 10, "sum", List.of("A"), List.of(2));
        assertFalse(SubtaskScorer.hasCycle(List.of(a, b)));
        assertFalse(SubtaskScorer.hasCycle(List.of()));
        assertFalse(SubtaskScorer.hasCycle(null));
    }

    @Test
    void multiSubtaskSum_totalIsSumOfEligible() {
        SubtaskConfig a = st("A", 20, "sum", null, List.of(1, 2));
        SubtaskConfig b = st("B", 30, "min", null, List.of(3, 4));
        SubtaskConfig c = st("C", 50, "max", null, List.of(5, 6));
        // 1,2 全过 → A=20；3 过 4 挂 → B(min)=0；5 挂 6 过(50-allocated=35?) 用数值 5→0,6→35 → C=max=35
        List<SubtaskScorer.SubtaskScore> r = SubtaskScorer.compute(List.of(a, b, c),
                Map.of(1, 10, 2, 10, 3, 15, 4, 0, 5, 0, 6, 35));
        assertEquals(20, r.get(0).getScore());
        assertEquals(0, r.get(1).getScore());
        assertEquals(35, r.get(2).getScore());
    }

    @Test
    void emptyCaseGroup_scoresZero() {
        SubtaskConfig a = st("A", 30, "sum", null, List.of());
        assertEquals(0, SubtaskScorer.compute(List.of(a), Map.of(1, 10)).get(0).getScore());
    }

    @Test
    void typeNormalization_unknownFallsBackToSum() {
        assertEquals(SubtaskConfig.TYPE_SUM, SubtaskConfig.normalizeType(null));
        assertEquals(SubtaskConfig.TYPE_SUM, SubtaskConfig.normalizeType("bogus"));
        assertEquals(SubtaskConfig.TYPE_MIN, SubtaskConfig.normalizeType("MIN"));
        assertEquals(SubtaskConfig.TYPE_MAX, SubtaskConfig.normalizeType(" Max "));
        assertTrue(SubtaskConfig.isValidType("sum"));
        assertFalse(SubtaskConfig.isValidType("avg"));
    }
}
