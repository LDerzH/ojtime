package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 组内题目；status 见 TaskItemStatus（todo/ac/given_up），ac 为终态不可逆。 */
@Data
@TableName("task_item")
public class TaskItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long problemId;

    /** 实际出题的知识点 id（第二步降级场景可能是前置点，独立列不与请求点绑定）。 */
    private Long kpId;

    /** 是否复测项。 */
    private Boolean isRetest;

    private String status;

    private OffsetDateTime createdAt;

    private OffsetDateTime finishedAt;
}
