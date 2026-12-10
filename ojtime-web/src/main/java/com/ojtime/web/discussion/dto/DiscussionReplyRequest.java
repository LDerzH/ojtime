package com.ojtime.web.discussion.dto;

import lombok.Data;

/**
 * 回复请求体。
 */
@Data
public class DiscussionReplyRequest {

    /** 回复正文（markdown），必填 */
    private String content;

    /** 被回复的回复 id（discussion_reply.id），可空；传则表示「回复某条回复」。 */
    private Long parentId;
}
