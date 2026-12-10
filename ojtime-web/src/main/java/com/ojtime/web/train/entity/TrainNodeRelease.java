package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 训练计划课次放行记录（表 train_node_release）。
 *
 * <p>教师主动解锁课次：即使学生上一课次未完成，也能进入被放行的课次。
 * student_id=NULL 表示全班放行；非空表示只放行该生。
 * 放行到第 seq 课次（含 seq 及之前的锁都放开）。</p>
 */
@Data
@TableName("train_node_release")
public class TrainNodeRelease {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    /** NULL = 全班放行；非空 = 只放行该生 */
    private Long studentId;

    /** 放行到第几课次（含） */
    private Integer seq;

    private Long releasedBy;

    private String note;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
