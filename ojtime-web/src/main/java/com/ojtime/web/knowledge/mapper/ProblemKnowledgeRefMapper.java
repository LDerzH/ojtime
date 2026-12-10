package com.ojtime.web.knowledge.mapper;

import com.ojtime.web.knowledge.dto.TagCountRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 题目 ↔ 知识点关联 Mapper（复合主键，自定义 SQL）。
 *
 * <p>「整体替换」后落到规范链接表 {@code problem_tag(problem_id, tag_id)}；
 * 知识点为 {@code tag} 表 {@code dimension='knowledge'} 行。</p>
 */
public interface ProblemKnowledgeRefMapper {

    /** 给题目挂一个知识点（幂等）。 */
    @Insert("INSERT INTO problem_tag(problem_id, tag_id) " +
            "VALUES(#{problemId}, #{knowledgeTagId}) ON CONFLICT DO NOTHING")
    int insertRef(@Param("problemId") Long problemId, @Param("knowledgeTagId") Long knowledgeTagId);

    /** 清空某题的全部知识点关联。 */
    @Delete("DELETE FROM problem_tag WHERE problem_id = #{problemId}")
    int deleteByProblemId(@Param("problemId") Long problemId);

    /** 删除某知识点的全部题目关联。 */
    @Delete("DELETE FROM problem_tag WHERE tag_id = #{knowledgeTagId}")
    int deleteByTag(@Param("knowledgeTagId") Long knowledgeTagId);

    /** 某题的知识点 id 列表。 */
    @Select("SELECT tag_id FROM problem_tag WHERE problem_id = #{problemId}")
    List<Long> selectTagIds(@Param("problemId") Long problemId);

    /** 某知识点下的题目 id 列表（含软删题不过滤，由上层决定）。 */
    @Select("SELECT problem_id FROM problem_tag WHERE tag_id = #{knowledgeTagId}")
    List<Long> selectProblemIds(@Param("knowledgeTagId") Long knowledgeTagId);

    /** 每个知识点关联的「在用题」数（列表/树展示用；仅 knowledge 维度）。 */
    @Select("SELECT r.tag_id AS \"knowledgeTagId\", count(DISTINCT r.problem_id) AS cnt "
            + "FROM problem_tag r "
            + "JOIN tag t ON t.id = r.tag_id AND t.dimension = 'knowledge' "
            + "JOIN problem p ON p.id = r.problem_id AND p.deleted = false "
            + "GROUP BY r.tag_id")
    List<TagCountRow> countActiveProblemsByTag();
}
