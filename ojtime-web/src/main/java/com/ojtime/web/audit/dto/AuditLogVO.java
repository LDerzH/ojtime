package com.ojtime.web.audit.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 审计日志条目 VO（阶段57）。
 */
@Data
public class AuditLogVO {

    private Long id;

    /** 操作人 user id；null = 系统 / 匿名。 */
    private Long actorId;

    /** 操作人用户名。 */
    private String actorName;

    private String actorDisplayName;

    private Long targetUserId;

    private String reason;

    private String failure;

    private java.util.List<RelatedUser> relatedUsers = java.util.List.of();

    public record RelatedUser(Long id, String displayName, String relation) {}

    /** 动作标识，如 {@code problem.create}。 */
    private String action;

    /** 动作中文名（由 {@code AuditActions} 翻译，未登记则为动作标识本身）。 */
    private String actionLabel;

    /** 目标类型。 */
    private String targetType;

    /** 目标 id。 */
    private String targetId;

    /** 目标名称 / 标题。 */
    private String targetName;

    /**
     * 目标显示名（阶段91）：仅 {@code targetType=user} 且目标用户可解析时非空，
     * 形如 {@code 用户名（实名）}（无实名则仅 {@code 用户名}）。
     * 其余情况为 {@code null}，前端回退到 {@link #targetName} / {@link #targetId}。
     */
    private String targetDisplayName;

    /**
     * 一句话中文摘要（阶段91）：由 {@code AuditSummary} 按动作 + 详情拼装，
     * 供列表「摘要」列展示；始终非空（模板匹配不到时回退动作中文名）。
     */
    private String summary;

    /**
     * 目标详情页站内路由（阶段91）：由后端按 targetType / targetId 生成，
     * 如 {@code /user/11}、{@code /problems/1001}、{@code /contests/44}。
     * 无对应详情页时（如 order / auth）为 {@code null}，前端渲染为纯文本。
     */
    private String targetRoute;

    /** 成功 / 失败。 */
    private Boolean success;

    /** 详情（JSON 文本）。 */
    private String detail;

    /** 来源 IP。 */
    private String ip;

    private OffsetDateTime createdAt;
}
