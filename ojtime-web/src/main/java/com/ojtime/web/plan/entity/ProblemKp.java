package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 题目→知识点标注，一题一点（uq_problem_kp_problem 保证）；level 见 KpLevel。 */
@Data
@TableName("problem_kp")
public class ProblemKp {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long problemId;

    private Long kpId;

    /** basic / adv。 */
    private String level;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
