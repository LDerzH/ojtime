package com.ojtime.web.message.dto;

import lombok.Data;

/** 发私信请求体（POST /api/messages）。 */
@Data
public class SendMessageRequest {

    private Long toUserId;

    /**
     * 目标会话 id（群聊 / 统一发信入口用）。与 {@link #toUserId} 二选一：
     * 传了 conversationId 时按会话成员校验并投递，忽略 toUserId。
     */
    private Long conversationId;

    private String content;

    /** 可空：关联题目内部 id（problem.id），题目答疑引用用 */
    private Long problemId;

    /** 可空：关联的用户文件 ID（user_file.id），传了就是发文件消息 */
    private Long fileId;
}
