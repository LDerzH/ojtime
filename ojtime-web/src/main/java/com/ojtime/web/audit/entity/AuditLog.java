package com.ojtime.web.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 审计日志（阶段57）。字段与 schema-stage57-audit-log.sql 保持一致。
 *
 * <p>每次「写操作」（增 / 删 / 改）落一行，用于事后追溯「谁在什么时候改了什么」。</p>
 *
 * <p>要点：</p>
 * <ul>
 *   <li>{@code actorId} 不加外键 —— 用户被删后日志仍需留存；另冗余 {@code actorName} 便于展示。</li>
 *   <li>{@code actorId} 为 {@code null} 表示系统 / 匿名操作（如定时清理）。</li>
 *   <li>{@code detail} 存 JSON 文本（改前改后 / 参数 / 异常等）。</li>
 * </ul>
 */
@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 操作人 user id；null = 系统 / 匿名。 */
    private Long actorId;

    /** 记录时操作人所属校区。 */
    private Long campusId;

    /** 操作人用户名（冗余，便于展示）。 */
    private String actorName;

    /** 动作标识，如 {@code problem.create} / {@code user.update} / {@code coin.adjust}。 */
    private String action;

    /** 目标类型，如 {@code problem} / {@code user} / {@code contest}。 */
    private String targetType;

    /** 目标 id；用字符串兼容 pid 等非数字目标。 */
    private String targetId;

    /** 目标名称 / 标题（便于人读）。 */
    private String targetName;

    /** 成功 / 失败。 */
    private Boolean success;

    /** 详情（JSON 文本）：改前改后 / 参数 / 异常等。 */
    private String detail;

    /** 来源 IP（可空）。 */
    private String ip;

    /** 记录时间。 */
    private OffsetDateTime createdAt;
}
