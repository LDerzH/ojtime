package com.ojtime.web.judge;

import com.ojtime.judge.objective.ObjectiveJudge;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ObjectiveSupport} 客观题标准答案 JSON / 学生答案 YAML 解析测试。
 *
 * <p>该类只依赖 Jackson + SnakeYAML，不触碰 Spring 容器，可直接 new 出来测。</p>
 */
class ObjectiveSupportTest {

    private final ObjectiveSupport support = new ObjectiveSupport();

    @Test
    void 解析标准答案保留题号与分值() {
        Map<String, ObjectiveJudge.AnswerDef> std =
                support.parseStdAnswers("{\"1\":[\"A\",5],\"2\":[[\"A\",\"C\"],4]}");
        assertEquals(2, std.size());
        assertEquals("A", std.get("1").getStdAnswer());
        assertEquals(5.0, std.get("1").getScore());
        assertEquals(List.of("A", "C"), std.get("2").getStdAnswer());
        assertEquals(4.0, std.get("2").getScore());
    }

    @Test
    void 标准答案为空或空白报错() {
        assertThrows(IllegalArgumentException.class, () -> support.parseStdAnswers(null));
        assertThrows(IllegalArgumentException.class, () -> support.parseStdAnswers("   "));
        assertThrows(IllegalArgumentException.class, () -> support.parseStdAnswers("{}"));
    }

    @Test
    void 标准答案非法JSON报错() {
        assertThrows(IllegalArgumentException.class, () -> support.parseStdAnswers("{not json"));
    }

    @Test
    void 标准答案缺少分值报错() {
        assertThrows(IllegalArgumentException.class, () -> support.parseStdAnswers("{\"1\":[\"A\"]}"));
    }

    @Test
    void 解析学生答案数字键归一为字符串() {
        Map<String, Object> ans = support.parseUserAnswer("1: B\n3: [A, C]\n");
        assertEquals(2, ans.size());
        assertEquals("B", ans.get("1"));
        assertEquals(List.of("A", "C"), ans.get("3"));
        assertTrue(ans.containsKey("1"));
    }

    @Test
    void 解析学生答案支持块标量多行文本() {
        Map<String, Object> ans = support.parseUserAnswer("4: |\n  第一行\n  第二行\n");
        assertEquals("第一行\n第二行\n", ans.get("4"));
    }

    @Test
    void 学生答案空或非映射报错() {
        assertThrows(IllegalArgumentException.class, () -> support.parseUserAnswer(null));
        assertThrows(IllegalArgumentException.class, () -> support.parseUserAnswer(""));
        assertThrows(IllegalArgumentException.class, () -> support.parseUserAnswer("just a scalar"));
        assertThrows(IllegalArgumentException.class, () -> support.parseUserAnswer("- a\n- b\n"));
    }

    @Test
    void 学生答案空串YAML映射返回空map() {
        assertTrue(support.parseUserAnswer("{}").isEmpty());
    }

    @Test
    void 解析结果可直接喂给ObjectiveJudge判满分() {
        Map<String, ObjectiveJudge.AnswerDef> std =
                support.parseStdAnswers("{\"1\":[\"A\",5],\"2\":[[\"A\",\"C\"],5]}");
        Map<String, Object> user = support.parseUserAnswer("1: A\n2: [C, A]\n");
        ObjectiveJudge.Result r = ObjectiveJudge.judge(user, std);
        assertTrue(r.isAccepted());
        assertEquals(10.0, r.getScore());
    }

    @Test
    void 答错时ObjectiveJudge判WA部分分() {
        Map<String, ObjectiveJudge.AnswerDef> std =
                support.parseStdAnswers("{\"1\":[\"A\",5],\"2\":[[\"A\",\"C\"],6]}");
        Map<String, Object> user = support.parseUserAnswer("1: B\n2: [A]\n");
        ObjectiveJudge.Result r = ObjectiveJudge.judge(user, std);
        assertTrue(!r.isAccepted());
        // 多选少选得 floor(6/2)=3
        assertEquals(3.0, r.getScore());
        assertInstanceOf(ObjectiveJudge.QuestionResult.class, r.getQuestions().get(0));
    }
}
