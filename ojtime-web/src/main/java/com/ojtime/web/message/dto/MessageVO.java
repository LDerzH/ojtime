package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 单条消息（GET /api/messages/with/{userId}）。 */
@Data
public class MessageVO {

    private Long id;

    private Long fromId;

    private Long toId;

    /** 所属会话 id（群聊消息必带；历史单聊消息迁移后也带） */
    private Long conversationId;

    private String content;

    /** 可空：关联题目内部 id（problem.id） */
    private Long problemId;

    /** 可空：引用题目的 pid（problem.pid），方便前端展示「P1001」 */
    private String problemPid;

    /** 可空：关联的用户文件 ID（user_file.id） */
    private Long fileId;

    /** 可空：文件名快照 */
    private String fileName;

    /** 可空：文件大小（字节） */
    private Long fileSize;

    /** 已读时间（NULL=未读） */
    private OffsetDateTime readAt;

    private OffsetDateTime createdAt;

    /** 审核状态：approved / pending / rejected（发件人据此看到「审核中」标记） */
    private String reviewStatus;

    private String reviewReason;

    /** 刚发出的内容是否进入审核（仅发送接口返回时置位，供前端弹提示） */
    private Boolean pendingReview;
}
