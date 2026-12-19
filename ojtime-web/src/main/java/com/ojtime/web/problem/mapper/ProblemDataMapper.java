package com.ojtime.web.problem.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.problem.entity.ProblemData;
import org.apache.ibatis.annotations.Select;

import org.apache.ibatis.annotations.Param;
import java.util.Collection;
import java.util.List;

/**
 * 题目测试数据 Mapper。
 */
public interface ProblemDataMapper extends BaseMapper<ProblemData> {
    @Select("SELECT id FROM problem WHERE id=#{id} AND NOT deleted FOR UPDATE")
    Long lockProblem(@Param("id") Long problemId);

    @Select("""
            <script>
            SELECT p.id AS "problemId", d.case_count AS "caseCount", d.storage_path AS "storagePath"
            FROM problem p
            LEFT JOIN LATERAL (
                SELECT case_count, storage_path, checker_type
                FROM problem_data
                WHERE problem_id = p.id
                ORDER BY version DESC LIMIT 1
            ) d ON true
            WHERE NOT p.deleted AND p.type = 'normal'
              AND COALESCE(d.checker_type, 'diff') = 'diff'
              <if test="ids != null">
                AND p.id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
              </if>
            </script>
            """)
    List<ProblemData> textDataInventory(@Param("ids") Collection<Long> ids);
}
