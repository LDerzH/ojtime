package com.ojtime.web.plan.mapper;

import com.ojtime.web.plan.dto.PlanProblemBriefRow;
import com.ojtime.web.plan.dto.PlanProblemTagRow;
import com.ojtime.web.plan.dto.PlanTagRow;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 标签导入专用只读 Mapper（表 {@code tag} / {@code problem_tag} / {@code problem}）。
 *
 * <p>标签库功能包（{@code taglib}）的 Mapper 面向标签管理页；导入算法需要
 * 「全量标签 + 每标签在用题数 + 题目-标签关系」三张扁平投影，单独放这里，
 * 避免与标签库内部结构耦合。全部只读，且只在教练手动触发的一次性导入中使用
 * （241 标签 / 2636 关系 / 1041 题，量级可忽略）。</p>
 */
public interface PlanTagReadMapper {

    /** 全部未删标签 + 关联在用题数（按维度、排序号、id 稳定排序）。 */
    @Select("SELECT t.id AS \"tagId\", t.name, t.dimension, t.level, t.is_leaf AS \"isLeaf\", "
            + "       t.parent_id AS \"parentId\", t.sort_order AS \"sortOrder\", t.path, "
            + "       (SELECT count(DISTINCT pt.problem_id) FROM problem_tag pt "
            + "          JOIN problem p ON p.id = pt.problem_id AND p.deleted = false "
            + "         WHERE pt.tag_id = t.id) AS \"problemCount\" "
            + "FROM tag t WHERE t.deleted = false "
            + "ORDER BY t.dimension, t.sort_order NULLS LAST, t.id")
    List<PlanTagRow> listTags();

    /** 题目 ↔ knowledge 维度标签的关系（只含未删标签与未删题目）。 */
    @Select("SELECT pt.problem_id AS \"problemId\", pt.tag_id AS \"tagId\" "
            + "FROM problem_tag pt "
            + "JOIN tag t ON t.id = pt.tag_id AND t.deleted = false AND t.dimension = 'knowledge' "
            + "JOIN problem p ON p.id = pt.problem_id AND p.deleted = false")
    List<PlanProblemTagRow> listKnowledgeProblemTags();

    /** 全部未删题目简要信息。 */
    @Select("SELECT id AS \"problemId\", pid, title, difficulty FROM problem WHERE deleted = false")
    List<PlanProblemBriefRow> listProblems();
}
