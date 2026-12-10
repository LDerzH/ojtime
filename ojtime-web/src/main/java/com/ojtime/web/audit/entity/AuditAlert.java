package com.ojtime.web.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 审计告警（阶段100「便于网站管理」· 审计告警）。
 *
 * <p>由 {@code AuditAlertJob} 每 10 分钟扫描 {@code audit_log} 近窗口内的异常密集操作，
 * 命中规则即落一行（同「规则 + 操作人 + 窗口」只记一条），并给站点所有者发系统私信。</p>
 *
 * <p>字段与 {@code schema-stage100-admin-tools.sql} 保持一致。</p>
 */
@Data
@TableName("audit_alert")
public class AuditAlert {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 规则标识（如 {@code mass.delete} / {@code mass.role} / {@code mass.mute}）。 */
    private String rule;

    /** 规则中文名。 */
    private String ruleLabel;

    /** 触发人 user id（告警均按人聚合，非空）。 */
    private Long actorId;

    /** 触发人用户名（冗余，用户被删后仍可读）。 */
    private String actorName;

    /** 命中次数（窗口内）。列名 {@code alarm_count}（避免 count 保留字）。 */
    private Integer alarmCount;

    /** 触发阈值。 */
    private Integer threshold;

    /** 统计窗口开始。 */
    private OffsetDateTime windowStart;

    /** 统计窗口结束。 */
    private OffsetDateTime windowEnd;

    /** 详情（JSON 文本：命中的动作 + 次数等）。 */
    private String detail;

    /** 处理状态：0=未处理 1=已处理。 */
    private Integer ackStatus;

    /** 处理人 user id（可空）。 */
    private Long ackBy;

    /** 处理时间（可空）。 */
    private OffsetDateTime ackAt;

    /** 记录时间。 */
    private OffsetDateTime createdAt;
}
