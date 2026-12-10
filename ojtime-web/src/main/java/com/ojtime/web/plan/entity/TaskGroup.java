package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 学习规划任务组；finishedAt 为 null 表示进行中（部分唯一索引每生最多一个）。 */
@Data
@TableName("task_group")
public class TaskGroup {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    /** null=进行中。 */
    private OffsetDateTime finishedAt;

    private OffsetDateTime createdAt;
}
