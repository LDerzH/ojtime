package com.ojtime.web.train.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.train.entity.TrainNodeRelease;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 训练计划课次放行记录 Mapper。
 */
@Mapper
public interface TrainNodeReleaseMapper extends BaseMapper<TrainNodeRelease> {

    /**
     * 某学生在某计划下的有效放行上限（max seq）。
     * 全班放行（student_id IS NULL）+ 该生个人放行，取最大值。
     * 无放行记录时返回 null。
     */
    @Select("""
            SELECT COALESCE(MAX(seq), 0)
            FROM train_node_release
            WHERE plan_id = #{planId}
              AND (student_id = #{studentId} OR student_id IS NULL)
            """)
    Integer selectReleaseLimit(@Param("planId") Long planId,
                               @Param("studentId") Long studentId);
}
