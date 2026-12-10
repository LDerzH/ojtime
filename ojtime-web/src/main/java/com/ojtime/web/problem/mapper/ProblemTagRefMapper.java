package com.ojtime.web.problem.mapper;

import com.ojtime.web.problem.TagProblemJoin;
import com.ojtime.web.taglib.entity.Tag;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 题目-标签关联 Mapper（表 {@code problem_tag(problem_id, tag_id)}，复合主键，自定义 SQL）。
 *
 * <p>「整体替换」后，旧的展示标签关联 {@code problem_tag_ref} 与知识点关联
 * {@code problem_knowledge_ref} 统一落到本表；标签定义来自规范库 {@code tag}。</p>
 */
public interface ProblemTagRefMapper {

    /** 给题目挂一个标签（幂等）。 */
    @Insert("INSERT INTO problem_tag(problem_id, tag_id) VALUES(#{problemId}, #{tagId}) " +
            "ON CONFLICT (problem_id, tag_id) DO NOTHING")
    int insertRef(@Param("problemId") Long problemId, @Param("tagId") Long tagId);

    /** 清空某题的所有标签。 */
    @Delete("DELETE FROM problem_tag WHERE problem_id = #{problemId}")
    int deleteByProblemId(@Param("problemId") Long problemId);

    /** 删除某标签的所有关联。 */
    @Delete("DELETE FROM problem_tag WHERE tag_id = #{tagId}")
    int deleteByTagId(@Param("tagId") Long tagId);

    /** 摘除某题的某个标签。 */
    @Delete("DELETE FROM problem_tag WHERE problem_id = #{problemId} AND tag_id = #{tagId}")
    int deleteRef(@Param("problemId") Long problemId, @Param("tagId") Long tagId);

    /** 某题的标签 id 列表。 */
    @Select("SELECT tag_id FROM problem_tag WHERE problem_id = #{problemId}")
    List<Long> selectTagIds(@Param("problemId") Long problemId);

    /** 某题的标签实体列表。 */
    @Select("SELECT t.* FROM tag t " +
            "JOIN problem_tag r ON t.id = r.tag_id " +
            "WHERE r.problem_id = #{problemId} ORDER BY t.dimension, t.id")
    List<Tag> selectTagsByProblemId(@Param("problemId") Long problemId);

    /** 批量取多题的标签（列表页用，避免 N+1）。 */
    @Select("<script>SELECT r.problem_id AS problemId, t.id AS id, t.name AS name, t.color AS color, "
            + "t.dimension AS dimension, t.parent_id AS parentId, t.is_leaf AS isLeaf "
            + "FROM problem_tag r JOIN tag t ON r.tag_id = t.id "
            + "WHERE r.problem_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "ORDER BY r.problem_id, t.dimension, t.id</script>")
    List<TagProblemJoin> selectTagsByProblemIds(@Param("ids") List<Long> ids);
}
