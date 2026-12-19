package com.ojtime.web.problem.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.problem.entity.ProblemData;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 题目测试数据 Mapper。
 */
public interface ProblemDataMapper extends BaseMapper<ProblemData> {
    @Select("""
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
            """)
    List<ProblemData> textDataInventory();
}
