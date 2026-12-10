package com.ojtime.web.problem.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.problem.entity.Problem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 题目 Mapper。
 */
public interface ProblemMapper extends BaseMapper<Problem> {

    /** 某标签（含其全部后代）下的题目 id 列表（列表页按 tagId 筛选用）。 */
    @Select("SELECT r.problem_id FROM problem_tag r WHERE r.tag_id = #{tagId}")
    List<Long> selectProblemIdsByTag(@Param("tagId") Long tagId);

    /** 多标签「任一命中」（OR）的题目 id 列表。 */
    @Select("<script>SELECT DISTINCT r.problem_id FROM problem_tag r WHERE r.tag_id IN "
            + "<foreach collection='tagIds' item='t' open='(' separator=',' close=')'>#{t}</foreach></script>")
    List<Long> selectProblemIdsByAnyTag(@Param("tagIds") List<Long> tagIds);

    /** 多标签「全部命中」（AND）的题目 id 列表：按题目分组，命中数 = 标签数。 */
    @Select("<script>SELECT r.problem_id FROM problem_tag r WHERE r.tag_id IN "
            + "<foreach collection='tagIds' item='t' open='(' separator=',' close=')'>#{t}</foreach> "
            + "GROUP BY r.problem_id HAVING count(DISTINCT r.tag_id) = #{n}</script>")
    List<Long> selectProblemIdsByAllTags(@Param("tagIds") List<Long> tagIds, @Param("n") int n);
}
