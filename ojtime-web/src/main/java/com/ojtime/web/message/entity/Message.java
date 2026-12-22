package com.ojtime.web.message.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 私信消息。字段与 schema-stage23-pm.sql 保持一致。
 *
 * <p>一对一私信（含「题目答疑」引用）。会话不做独立 thread 表，
 * 按无序对 {@code (least(from_id,to_id), greatest(from_id,to_id))} 分组。</p>
 */
@Data
@TableName("pm_message")
public class Message {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 发件人 users.id */
    private Long fromId;

    /** 收件人 users.id（群聊消息固定为群主 users.id，配合 conversationId 标识群） */
    private Long toId;

    /** 所属会话 pm_conversation.id（可空：仅历史极端数据可能为空，新消息必带） */
    private Long conversationId;

    /** 正文 */
    private String content;

    /** 可空：关联题目内部 id（problem.id），用于题目答疑引用 */
    private Long problemId;

    /** 可空：关联的用户文件 ID（user_file.id），附件消息用 */
    private Long fileId;

    /** 可空：文件名快照（展示用，不用联表查 user_file） */
    private String fileName;

    /** 可空：文件大小快照（字节） */
    private Long fileSize;

    /** 已读时间（NULL=未读） */
    private OffsetDateTime readAt;

    /** 软删时间（NULL=未删）；阶段99 私信管理：管理员软删后对普通用户不可见 */
    private OffsetDateTime deletedAt;

    /** 软删操作人 users.id（NULL=未删）；阶段99 */
    private Long deletedBy;

    private OffsetDateTime createdAt;

    /**
     * 审核状态（阶段212）：{@code approved}=正常投递；{@code pending}=待审（收件人看不到，仅发件人与管理员可见）；
     * {@code rejected}=已驳回（收件人永不可见）。
     */
    private String reviewStatus;

    /** 命中标签（云审核 / AI 给出的违规类型） */
    private String reviewLabel;

    private String reviewReason;

    /** 命中引擎：aliyun / ai */
    private String reviewEngine;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    /** AI 复审结论：true=认为可投递 false=认为应拦截 null=未复审 */
    private Boolean aiReviewAllow;

    /** AI 复审理由（一句话） */
    private String aiReviewReason;

    /** AI 复审时间 */
    private OffsetDateTime aiReviewedAt;
}
