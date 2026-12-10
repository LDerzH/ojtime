package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 管理端单条私信（GET /api/admin/pm/with、/recycle）。 */
@Data
public class AdminPmMessageVO {

    private Long id;

    private Long fromId;

    private String fromUsername;

    private Long toId;

    private String toUsername;

    private String content;

    /** 可空：关联题目内部 id */
    private Long problemId;

    private OffsetDateTime readAt;

    private OffsetDateTime createdAt;

    /** 软删时间（NULL=未删） */
    private OffsetDateTime deletedAt;

    /** 软删操作人 users.id */
    private Long deletedBy;
}
