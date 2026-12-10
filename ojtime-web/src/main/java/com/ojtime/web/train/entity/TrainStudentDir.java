package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 计划内「每学生」的方向覆盖（表 train_student_dir，P4 班级面板）。
 *
 * <p>存在该行 = 该生方向被单独调整（否则继承班级方向）。{@code intent} 为自然语言意向。</p>
 *
 * <p>复合主键 (plan_id, student_id)，故<b>不使用</b> {@code selectById/updateById/deleteById}，
 * 一律用 {@code LambdaQueryWrapper} 精确到 (planId, studentId)。</p>
 */
@Data
@TableName("train_student_dir")
public class TrainStudentDir {

    private Long planId;

    private Long studentId;

    private String tagIds;

    private Integer difficultyMin;

    private Integer difficultyMax;

    private String description;

    private String intent;

    private OffsetDateTime updatedAt;
}
