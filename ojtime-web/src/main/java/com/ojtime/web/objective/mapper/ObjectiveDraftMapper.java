package com.ojtime.web.objective.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.objective.entity.ObjectiveDraft;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 客观题作答草稿 Mapper（阶段67）。
 */
public interface ObjectiveDraftMapper extends BaseMapper<ObjectiveDraft> {

    /**
     * 原子 upsert（本人 + 题目唯一）：无则插入、有则覆盖。
     *
     * <p>依赖表上的唯一约束 {@code objective_draft_user_problem_uk}，避免「先查后写」的并发竞态。</p>
     *
     * @return 受影响行数（1）
     */
    @Insert("INSERT INTO objective_draft (user_id, problem_id, answers, updated_at) "
            + "VALUES (#{userId}, #{problemId}, #{answers}, now()) "
            + "ON CONFLICT (user_id, problem_id) "
            + "DO UPDATE SET answers = EXCLUDED.answers, updated_at = now()")
    int upsert(@Param("userId") Long userId,
               @Param("problemId") Long problemId,
               @Param("answers") String answers);
}
