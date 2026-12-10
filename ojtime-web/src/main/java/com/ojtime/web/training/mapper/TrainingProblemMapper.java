package com.ojtime.web.training.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.training.entity.TrainingProblem;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * 训练题单-题目关联 Mapper。
 */
public interface TrainingProblemMapper extends BaseMapper<TrainingProblem> {

    /** 删除某题单的全部题目关联（编辑时全量重写）。 */
    @Delete("DELETE FROM training_problem WHERE training_id = #{trainingId}")
    int deleteByTrainingId(@Param("trainingId") Long trainingId);
}
