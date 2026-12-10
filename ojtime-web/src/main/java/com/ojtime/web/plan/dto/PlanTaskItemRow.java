package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 任务项连题查询行（today 接口 / 放弃校验共用）。
 *
 * <p>level 取自 problem_kp 标注（task_item 表本身不存档位）；
 * submitted 由 record 表 EXISTS 子查询给出（含 CE 等任意状态）。</p>
 */
@Data
public class PlanTaskItemRow {

    private Long itemId;
    private Long groupId;
    private Long problemId;
    private Long kpId;
    private Boolean isRetest;
    /** todo / ac / given_up。 */
    private String status;
    private OffsetDateTime finishedAt;

    private String pid;
    private String title;
    /** basic / adv（来自 problem_kp）。 */
    private String level;

    /** 该生是否对本题有过任意提交（record EXISTS，含 CE）。 */
    private Boolean submitted;
}
