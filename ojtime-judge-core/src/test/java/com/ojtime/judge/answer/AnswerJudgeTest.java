package com.ojtime.judge.answer;

import com.ojtime.judge.checker.DiffChecker;
import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.JudgeResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AnswerJudgeTest {

    @Test
    void allCasesMatch_ac100() {
        JudgeResult r = AnswerJudge.judge(List.of("42", "42", "42"), "42");
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(100, r.getScore());
        assertEquals(3, r.getCases().size());
        for (var c : r.getCases()) {
            assertEquals(JudgeStatus.AC, c.getStatus());
        }
    }

    @Test
    void partialMatch_scalesScore() {
        // 3 case 中 2 个标准答案为 7，1 个为 8 → 提交 7 → 2/3 ≈ 67
        JudgeResult r = AnswerJudge.judge(List.of("7", "8", "7"), "7");
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(67, r.getScore());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
        assertEquals(JudgeStatus.WA, r.getCases().get(1).getStatus());
        assertEquals(JudgeStatus.AC, r.getCases().get(2).getStatus());
    }

    @Test
    void allWrong_waScoreZero() {
        JudgeResult r = AnswerJudge.judge(List.of("1", "2"), "999");
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0, r.getScore());
    }

    @Test
    void trimModeIgnoresEdgeWhitespace() {
        JudgeResult r = AnswerJudge.judge(List.of("hello\nworld\n"), "  hello  \n world ");
        assertEquals(JudgeStatus.AC, r.getStatus());
    }

    @Test
    void multiLineAnswer_comparedWhole() {
        String ans = "line1\nline2";
        JudgeResult r = AnswerJudge.judge(List.of("line1\nline2"), ans);
        assertEquals(JudgeStatus.AC, r.getStatus());
        JudgeResult r2 = AnswerJudge.judge(List.of("line1"), ans);
        assertEquals(JudgeStatus.WA, r2.getStatus());
    }

    @Test
    void emptyExpected_throws() {
        assertThrows(IllegalArgumentException.class, () -> AnswerJudge.judge(List.of(), "x"));
        assertThrows(IllegalArgumentException.class, () -> AnswerJudge.judge(null, "x"));
    }

    @Test
    void exactChecker_respectsWhitespace() {
        JudgeResult r = AnswerJudge.judge(List.of("42"), " 42 ", new DiffChecker(true));
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    // ------------------------------------------------------------------
    // 多答案文件（阶段64）：每个 case 命中任一文件即 AC
    // ------------------------------------------------------------------

    @Test
    void multiFile_anyFileMatchesCase() {
        // 两文件：「3」「7」；case 期望分别为 3、7 → 各命中其一 → 全 AC
        JudgeResult r = AnswerJudge.judgeFiles(List.of("3", "7"), List.of("3", "7"));
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(100, r.getScore());
        assertEquals(2, r.getCases().size());
        for (var c : r.getCases()) {
            assertEquals(JudgeStatus.AC, c.getStatus());
        }
    }

    @Test
    void multiFile_partialScoring() {
        // 三 case 期望 1/2/3；文件只有「1」「2」→ 命中前两点（按点给分：[33,33,34]）→ 33+33=66
        JudgeResult r = AnswerJudge.judgeFiles(List.of("1", "2", "3"), List.of("1", "2"));
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(66, r.getScore());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
        assertEquals(JudgeStatus.AC, r.getCases().get(1).getStatus());
        assertEquals(JudgeStatus.WA, r.getCases().get(2).getStatus());
    }

    @Test
    void multiFile_allMiss_scoreZero() {
        JudgeResult r = AnswerJudge.judgeFiles(List.of("1", "2"), List.of("8", "9"));
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(0, r.getScore());
    }

    @Test
    void multiFile_singleFileSameAsSingleText() {
        // 单元素列表与旧单文本行为完全一致
        JudgeResult a = AnswerJudge.judge(List.of("7", "8"), "7");
        JudgeResult b = AnswerJudge.judgeFiles(List.of("7", "8"), List.of("7"));
        assertEquals(a.getStatus(), b.getStatus());
        assertEquals(a.getScore(), b.getScore());
        assertEquals(a.getCases().size(), b.getCases().size());
        for (int i = 0; i < a.getCases().size(); i++) {
            assertEquals(a.getCases().get(i).getStatus(), b.getCases().get(i).getStatus());
        }
    }

    @Test
    void multiFile_emptyOrNullListTreatedAsSingleEmpty() {
        // 空列表 / null → 按单个空答案处理（与旧行为一致：与空期望匹配则 AC）
        assertEquals(JudgeStatus.AC, AnswerJudge.judgeFiles(List.of(""), List.of()).getStatus());
        assertEquals(JudgeStatus.AC, AnswerJudge.judgeFiles(List.of(""), (List<String>) null).getStatus());
        assertEquals(JudgeStatus.WA, AnswerJudge.judgeFiles(List.of("x"), List.of()).getStatus());
    }

    @Test
    void multiFile_nullElementTreatedAsEmpty() {
        JudgeResult r = AnswerJudge.judgeFiles(List.of("x", ""), java.util.Arrays.asList("x", null));
        assertEquals(JudgeStatus.AC, r.getStatus());
    }

    @Test
    void multiFile_emptyExpected_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> AnswerJudge.judgeFiles(List.of(), List.of("a")));
        assertThrows(IllegalArgumentException.class,
                () -> AnswerJudge.judgeFiles(null, List.of("a")));
    }
}
