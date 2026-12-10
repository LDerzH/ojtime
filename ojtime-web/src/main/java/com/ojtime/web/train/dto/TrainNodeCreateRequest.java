package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 新增课次节点请求。 */
@Data
public class TrainNodeCreateRequest {
    private String title;
    private String target;
    private String unlock;
    private OffsetDateTime deadline;
    /** 插入到第几个 seq（1-based）；不传或 ≤0 表示追加到末尾。 */
    private Integer position;
    /** 班级基础变更：是否让已单独调整的学生跟随；默认不跟随。 */
    private Boolean applyToOverridden;
}
