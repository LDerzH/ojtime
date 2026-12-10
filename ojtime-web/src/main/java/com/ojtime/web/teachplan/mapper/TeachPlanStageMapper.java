package com.ojtime.web.teachplan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.teachplan.entity.TeachPlanStage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** TeachPlanStage Mapper（155 Slice1）。 */
public interface TeachPlanStageMapper extends BaseMapper<TeachPlanStage> {

    /** 该阶段被多少个训练计划引用（train_plan.teach_stage_id）。 */
    @Select("SELECT count(*) FROM train_plan WHERE teach_stage_id = #{stageId}")
    Long selectTrainPlanRefCount(@Param("stageId") Long stageId);
}
