package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 训练计划-手动分配学生（表 train_plan_student）。 */
@Data
@TableName("train_plan_student")
public class TrainPlanStudent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Long studentId;

    /** 绑定的计划版本 id（null=跟随最新）。 */
    private Long versionId;

    private OffsetDateTime createdAt;
}
