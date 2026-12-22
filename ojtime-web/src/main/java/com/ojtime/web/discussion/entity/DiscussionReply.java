package com.ojtime.web.discussion.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 讨论回复（楼层）。字段与 schema-stage17-discussion.sql 保持一致。
 */
@Data
@TableName("discussion_reply")
public class DiscussionReply {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属帖子 discussion.id */
    private Long discussionId;

    /** 回复正文（markdown） */
    private String content;

    /** 作者 users.id */
    private Long authorId;

    /** 被回复的回复 id（discussion_reply.id），可空；为空表示回复主楼。 */
    private Long parentId;

    /** 是否软删除 */
    private Boolean deleted;

    private OffsetDateTime createdAt;

    /**
     * 审核状态（阶段211）：
     * {@code approved}=正常显示；{@code pending}=待审（仅作者与管理员可见）；
     * {@code rejected}=已驳回（仅作者与管理员可见）。
     */
    private String reviewStatus;

    /** 命中标签（云审核 / AI 给出的违规类型） */
    private String reviewLabel;

    private String reviewReason;

    private String reviewedContent;

    /** 命中引擎：aliyun / ai */
    private String reviewEngine;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    /** AI 复审结论：true=认为可放出 false=认为应隐藏 null=未复审 */
    private Boolean aiReviewAllow;

    /** AI 复审理由（一句话） */
    private String aiReviewReason;

    /** AI 复审时间 */
    private OffsetDateTime aiReviewedAt;
}
