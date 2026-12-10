package com.ojtime.web.problem;

import com.ojtime.judge.score.SubtaskConfig;
import com.ojtime.web.problem.dto.SubtaskVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 子任务配置校验 / 序列化 / 解析测试（阶段66）。
 */
class SubtaskSupportTest {

    private static SubtaskVO vo(String id, int score, String type, List<String> deps, List<Integer> cases) {
        SubtaskVO v = new SubtaskVO();
        v.setId(id);
        v.setScore(score);
        v.setType(type);
        v.setDependsOn(deps == null ? new ArrayList<>() : new ArrayList<>(deps));
        v.setCases(cases == null ? new ArrayList<>() : new ArrayList<>(cases));
        return v;
    }

    @Test
    void validConfig_normalized() {
        List<SubtaskVO> in = List.of(
                vo("A", 30, "SUM", null, List.of(1, 2)),
                vo("B", 70, "min", List.of("A"), List.of(3)));
        List<SubtaskVO> out = SubtaskSupport.validate(in, 3);
        assertEquals(2, out.size());
        assertEquals("sum", out.get(0).getType());
        assertEquals(SubtaskConfig.TYPE_MIN, out.get(1).getType());
        assertEquals(List.of("A"), out.get(1).getDependsOn());
    }

    @Test
    void blankType_defaultsToSum() {
        List<SubtaskVO> out = SubtaskSupport.validate(List.of(vo("A", 10, "  ", null, List.of(1))), 1);
        assertEquals(SubtaskConfig.TYPE_SUM, out.get(0).getType());
    }

    @Test
    void emptyList_clears() {
        assertTrue(SubtaskSupport.validate(null, 3).isEmpty());
        assertTrue(SubtaskSupport.validate(List.of(), 3).isEmpty());
    }

    @Test
    void duplicateId_rejected() {
        List<SubtaskVO> in = List.of(
                vo("A", 30, "sum", null, List.of(1)),
                vo("A", 70, "sum", null, List.of(2)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(in, 2));
        assertTrue(e.getMessage().contains("重复"));
    }

    @Test
    void blankId_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(List.of(vo("  ", 10, "sum", null, List.of(1))), 1));
    }

    @Test
    void negativeScore_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(List.of(vo("A", -1, "sum", null, List.of(1))), 1));
    }

    @Test
    void invalidType_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(List.of(vo("A", 10, "avg", null, List.of(1))), 1));
    }

    @Test
    void caseOutOfRange_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(List.of(vo("A", 10, "sum", null, List.of(5))), 3));
    }

    @Test
    void duplicateGrouping_rejected() {
        List<SubtaskVO> in = List.of(
                vo("A", 30, "sum", null, List.of(1, 2)),
                vo("B", 70, "sum", null, List.of(2, 3)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(in, 3));
        assertTrue(e.getMessage().contains("重复分组"));
    }

    @Test
    void unknownDependency_rejected() {
        List<SubtaskVO> in = List.of(vo("B", 70, "sum", List.of("A"), List.of(2)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(in, 2));
        assertTrue(e.getMessage().contains("不存在"));
    }

    @Test
    void selfDependency_rejected() {
        List<SubtaskVO> in = List.of(vo("A", 10, "sum", List.of("A"), List.of(1)));
        assertThrows(IllegalArgumentException.class, () -> SubtaskSupport.validate(in, 1));
    }

    @Test
    void cycle_rejected() {
        List<SubtaskVO> in = List.of(
                vo("A", 10, "sum", List.of("B"), List.of(1)),
                vo("B", 10, "sum", List.of("A"), List.of(2)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SubtaskSupport.validate(in, 2));
        assertTrue(e.getMessage().contains("环"));
    }

    @Test
    void jsonRoundTrip() {
        List<SubtaskVO> in = List.of(
                vo("A", 30, "sum", null, List.of(1, 2)),
                vo("B", 70, "min", List.of("A"), List.of(3)));
        String json = SubtaskSupport.toJson(in);
        assertTrue(json.contains("\"if\":[\"A\"]"));
        List<SubtaskConfig> parsed = SubtaskSupport.parseConfig(json);
        assertEquals(2, parsed.size());
        assertEquals("B", parsed.get(1).getId());
        assertEquals(List.of("A"), parsed.get(1).dependencies());
        assertEquals(List.of(3), parsed.get(1).caseIndices());
    }

    @Test
    void parseInvalid_returnsEmpty() {
        assertTrue(SubtaskSupport.parseConfig(null).isEmpty());
        assertTrue(SubtaskSupport.parseConfig("").isEmpty());
        assertTrue(SubtaskSupport.parseConfig("{not json").isEmpty());
        assertTrue(SubtaskSupport.parseConfig("[]").isEmpty());
    }

    @Test
    void toJson_empty_returnsNull() {
        assertNull(SubtaskSupport.toJson(List.of()));
        assertNull(SubtaskSupport.toJson(null));
    }
}
