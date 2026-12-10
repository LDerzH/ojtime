package com.ojtime.web.audit.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 审计告警行（阶段100）。
 */
@Data
public class AuditAlertVO {

    private Long id;

    /** 规则标识。 */
    private String rule;

    /** 规则中文名。 */
    private String ruleLabel;

    /** 触发人 user id。 */
    private Long actorId;

    /** 触发人用户名。 */
    private String actorName;

    /** 命中次数。 */
    private Integer alarmCount;

    /** 阈值。 */
    private Integer threshold;

    /** 统计窗口开始 / 结束。 */
    private OffsetDateTime windowStart;
    private OffsetDateTime windowEnd;

    /** 详情（JSON 文本）。 */
    private String detail;

    /** 是否已处理。 */
    private Boolean acknowledged;

    private Long ackBy;
    private OffsetDateTime ackAt;

    private OffsetDateTime createdAt;
}
