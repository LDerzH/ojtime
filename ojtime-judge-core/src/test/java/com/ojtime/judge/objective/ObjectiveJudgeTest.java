package com.ojtime.judge.objective;

import com.ojtime.judge.enums.JudgeStatus;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ObjectiveJudge} 单元测试：覆盖五种控件对/错、多选部分分、空答案、缺题号、总分与状态。
 */
class ObjectiveJudgeTest {

    private static ObjectiveJudge.AnswerDef single(String std, double score) {
        return new ObjectiveJudge.AnswerDef(std, score);
    }

    private static ObjectiveJudge.AnswerDef multi(List<String> std, double score) {
        return new ObjectiveJudge.AnswerDef(std, score);
    }

    @Test
    void selectCorrectAndWrong() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));

        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("1", "B"), std);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(3.0, r.getScore(), 1e-9);
        assertEquals("Correct", r.getQuestions().get(0).getMessage());

        r = ObjectiveJudge.judge(Map.of("1", "A"), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0.0, r.getScore(), 1e-9);
        assertEquals("Incorrect", r.getQuestions().get(0).getMessage());
    }

    @Test
    void selectTrimsStudentAnswer() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));
        // 学生答案带首尾空白 → trim 后仍判对
        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("1", "  B \n"), std);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(3.0, r.getScore(), 1e-9);
    }

    @Test
    void inputCorrectAndWrong() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("2", single("2", 2));

        assertEquals(JudgeStatus.AC, ObjectiveJudge.judge(Map.of("2", "2"), std).getStatus());
        assertEquals(0.0, ObjectiveJudge.judge(Map.of("2", "3"), std).getScore(), 1e-9);
    }

    @Test
    void multiselectFullPartialWrong() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("3", multi(List.of("A", "C"), 6));

        // 全对（顺序无关）
        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("3", List.of("C", "A")), std);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(6.0, r.getScore(), 1e-9);
        assertEquals("Correct", r.getQuestions().get(0).getMessage());

        // 部分对：少选一个 → floor(6/2)=3，状态 WA
        r = ObjectiveJudge.judge(Map.of("3", List.of("A")), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(3.0, r.getScore(), 1e-9);
        assertEquals("Partially Correct", r.getQuestions().get(0).getMessage());

        // 有错选 → 0
        r = ObjectiveJudge.judge(Map.of("3", List.of("A", "D")), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0.0, r.getScore(), 1e-9);
        assertEquals("Incorrect", r.getQuestions().get(0).getMessage());

        // 全错 → 0
        r = ObjectiveJudge.judge(Map.of("3", List.of("B", "D")), std);
        assertEquals(0.0, r.getScore(), 1e-9);
    }

    @Test
    void multiselectScalarUserAnswer() {
        // 学生多选写成标量 "A"（YAML 非数组）→ 视作单元素集合
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("3", multi(List.of("A", "C"), 6));
        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("3", "A"), std);
        assertEquals(3.0, r.getScore(), 1e-9); // 部分对 floor(6/2)
        assertEquals("Partially Correct", r.getQuestions().get(0).getMessage());
    }

    @Test
    void textareaMultiline() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("4", single("1\n2\n3", 4));

        // 多行字符串相等 → AC（学生答案尾随换行被 trim）
        assertEquals(JudgeStatus.AC, ObjectiveJudge.judge(Map.of("4", "1\n2\n3\n"), std).getStatus());
        assertEquals(JudgeStatus.AC, ObjectiveJudge.judge(Map.of("4", "1\n2\n3"), std).getStatus());

        // 内容不同 → WA
        assertEquals(JudgeStatus.WA, ObjectiveJudge.judge(Map.of("4", "1\n2\n4"), std).getStatus());
    }

    @Test
    void dropdown() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("5", single("选项2", 5));
        assertEquals(JudgeStatus.AC, ObjectiveJudge.judge(Map.of("5", "选项2"), std).getStatus());
        assertEquals(JudgeStatus.WA, ObjectiveJudge.judge(Map.of("5", "选项1"), std).getStatus());
    }

    @Test
    void emptyAnswer() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));

        // 空串 → No answer
        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("1", ""), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0.0, r.getScore(), 1e-9);
        assertEquals("No answer", r.getQuestions().get(0).getMessage());
    }

    @Test
    void missingQuestion() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));
        std.put("2", single("C", 2));

        // 学生只答了第 1 题，第 2 题缺号 → No answer
        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("1", "B"), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(3.0, r.getScore(), 1e-9);
        assertEquals("No answer", r.getQuestions().get(1).getMessage());
    }

    @Test
    void totalScoreAndStatus() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));
        std.put("2", single("2", 2));
        std.put("3", multi(List.of("A", "C"), 3));
        std.put("4", single("1\n2\n3", 2));

        // 全对 → AC，总分 = 3+2+3+2 = 10
        Map<String, Object> full = new LinkedHashMap<>();
        full.put("1", "B");
        full.put("2", "2");
        full.put("3", List.of("A", "C"));
        full.put("4", "1\n2\n3");
        ObjectiveJudge.Result r = ObjectiveJudge.judge(full, std);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(10.0, r.getScore(), 1e-9);
        assertEquals(4, r.getQuestions().size());

        // 错一题 → WA，总分 = 3+0+3+2 = 8
        Map<String, Object> partial = new LinkedHashMap<>(full);
        partial.put("2", "3");
        r = ObjectiveJudge.judge(partial, std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(8.0, r.getScore(), 1e-9);
        assertFalse(r.isAccepted());

        // 多选部分对 → floor(3/2)=1，总分 = 3+2+1+2 = 8
        Map<String, Object> multiPartial = new LinkedHashMap<>(full);
        multiPartial.put("3", List.of("A"));
        r = ObjectiveJudge.judge(multiPartial, std);
        assertEquals(8.0, r.getScore(), 1e-9);
        assertTrue(r.getStatus() == JudgeStatus.WA);
    }

    @Test
    void fractionalScore() {
        // 1.5 分小题（真实迁移数据 KGT0002 场景）
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("18", single("A", 1.5));
        std.put("19", single("A", 1.5));

        ObjectiveJudge.Result r = ObjectiveJudge.judge(Map.of("18", "A", "19", "B"), std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(1.5, r.getScore(), 1e-9); // 1.5 + 0
    }

    @Test
    void emptyStdAnswersRejected() {
        assertThrows(IllegalArgumentException.class, () -> ObjectiveJudge.judge(Map.of("1", "A"), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> ObjectiveJudge.judge(Map.of("1", "A"), null));
    }

    @Test
    void nullUserAnswerTreatedAsAllMissing() {
        Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
        std.put("1", single("B", 3));
        ObjectiveJudge.Result r = ObjectiveJudge.judge(null, std);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0.0, r.getScore(), 1e-9);
        assertEquals("No answer", r.getQuestions().get(0).getMessage());
    }
}
