package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 计划内「每学生覆盖」的一行（表 train_student_override，P4 班级面板）。
 *
 * <p>粒度 = (plan_id, student_id, seq)：对该生第 seq 次课的覆盖（标题/目标/解锁/题目），
 * 或 {@code removed=true} 表示该生删掉此课次。学生有效方案 = 班级基础 ⊕ 覆盖（按 seq 合并）。</p>
 */
@Data
@TableName("train_student_override")
public class TrainStudentOverride {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Long studentId;

    private Integer seq;

    private String title;

    private String target;

    private String unlock;

    /** 题目列表 JSON：[{problemId,required,target,sortOrder}] */
    private String problems;

    /** true=该生删掉此课次。 */
    private Boolean removed;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
