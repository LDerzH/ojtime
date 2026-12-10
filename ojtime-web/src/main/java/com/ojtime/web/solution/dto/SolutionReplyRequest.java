package com.ojtime.web.solution.dto;

import lombok.Data;

/**
 * 题解回复请求体。
 */
@Data
public class SolutionReplyRequest {

    /** 回复正文（markdown），必填 */
    private String content;

    /** 被回复的回复 id（solution_reply.id），可空；传则表示「回复某条回复」。 */
    private Long parentId;
}
