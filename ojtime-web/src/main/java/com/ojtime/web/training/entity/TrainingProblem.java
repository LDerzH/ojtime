package com.ojtime.web.training.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 训练题单-题目关联（有序）。
 */
@Data
@TableName("training_problem")
public class TrainingProblem {

    private Long trainingId;

    private Long problemId;

    private Integer sortOrder;
}
