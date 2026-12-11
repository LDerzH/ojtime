package com.ojtime.web.solution.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题解（阶段19·独立模块）。字段与 schema-stage19-discussion-cats.sql 中的 solution 表一致。
 *
 * <p>题解是与讨论区解耦的独立内容：problem_id（必绑题目内部 id）、title、content（markdown）、
 * author_id、views（浏览量）、deleted（软删）。</p>
 *
 * <p>审核（2026-10-07）：新增 {@code status}（pending/approved/rejected）、
 * {@code review_reason}、{@code reviewed_at}、{@code reviewed_by}。
 * 学生提交 → pending；教师/管理员身份提交 → approved；审核由 solution.moderate 执行。</p>
 */
@Data
@TableName("solution")
public class Solution {

    /** 待审 */
    public static final String STATUS_PENDING = "pending";
    /** 已通过 */
    public static final String STATUS_APPROVED = "approved";
    /** 已驳回 */
    public static final String STATUS_REJECTED = "rejected";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联题目内部 id（problem.id），必填 */
    private Long problemId;

    /** 标题，最长 255 字符 */
    private String title;

    /** 正文（markdown） */
    private String content;

    /** 作者 users.id */
    private Long authorId;

    /** 浏览量 */
    private Integer views;

    /** 是否软删除 */
    private Boolean deleted;

    /** 审核状态：pending / approved / rejected */
    private String status;

    /** 驳回理由（rejected 时填写，作者可见） */
    private String reviewReason;

    private Integer reviewRound;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    /** 审核人 users.id */
    private Long reviewedBy;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
