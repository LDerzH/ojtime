package com.ojtime.web.knowledge.mapper;

import com.ojtime.web.knowledge.dto.DifficultyCountRow;
import com.ojtime.web.knowledge.dto.RelevelCandidateVO;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 数据质量统计 Mapper（D11 看板 · 纯 SQL 聚合，只读）。
 */
public interface DataQualityMapper {

    /** 在用题总数。 */
    @Select("SELECT count(*) FROM problem WHERE deleted = false")
    long countActiveProblems();

    /** 有 ≥1 个知识点的在用题数（知识点覆盖率分子）。 */
    @Select("SELECT count(DISTINCT r.problem_id) FROM problem_tag r "
            + "JOIN tag t ON t.id = r.tag_id AND t.dimension = 'knowledge' "
            + "JOIN problem p ON p.id = r.problem_id AND p.deleted = false")
    long countActiveWithKnowledge();

    /** 有 ≥1 个标签（任意维度）的在用题数（对照）。 */
    @Select("SELECT count(DISTINCT r.problem_id) FROM problem_tag r "
            + "JOIN problem p ON p.id = r.problem_id AND p.deleted = false")
    long countActiveWithTag();

    /** 难度缺失（NULL）的在用题数。 */
    @Select("SELECT count(*) FROM problem WHERE deleted = false AND difficulty IS NULL")
    long countActiveDifficultyNull();

    /** 有已发布题解（solution.deleted=false）的在用题数。 */
    @Select("SELECT count(DISTINCT s.problem_id) FROM solution s "
            + "JOIN problem p ON p.id = s.problem_id AND p.deleted = false WHERE s.deleted = false")
    long countActiveWithSolution();

    /** 难度分布（1–10 + null）。 */
    @Select("SELECT difficulty, count(*) AS cnt FROM problem WHERE deleted = false "
            + "GROUP BY difficulty ORDER BY difficulty NULLS LAST")
    List<DifficultyCountRow> difficultyDistribution();

    /** 待重标候选（全部在用题，供管理员逐条复核）。 */
    @Select("SELECT id AS problem_id, pid, title, difficulty AS current_difficulty FROM problem "
            + "WHERE deleted = false ORDER BY id")
    List<RelevelCandidateVO> relevelCandidates();

    /** problem_hint 表是否存在（返回 null 表示不存在）。 */
    @Select("SELECT to_regclass('public.problem_hint')")
    String problemHintTable();

    /** 标签关联总行数（problem_tag）。 */
    @Select("SELECT count(*) FROM problem_tag")
    long countRefs();

    /** 前置关系总行数（knowledge_prerequisite）。 */
    @Select("SELECT count(*) FROM knowledge_prerequisite")
    long countPrerequisites();

    /** 知识点（未删除）总数。 */
    @Select("SELECT count(*) FROM tag WHERE deleted = false AND dimension = 'knowledge'")
    long countKnowledgeTags();

    /** 知识点根节点（未删除）数。 */
    @Select("SELECT count(*) FROM tag WHERE deleted = false AND dimension = 'knowledge' AND parent_id IS NULL")
    long countKnowledgeRoots();
}
