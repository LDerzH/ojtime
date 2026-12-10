package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 会话行（GET /api/messages/threads）。
 *
 * <p>以「对端用户」为单位的会话摘要：最后一条消息 + 未读数。</p>
 */
@Data
public class ThreadVO {

    /** 对端用户 id */
    private Long otherUserId;

    private String otherUsername;

    private String otherRealname;

    /** 该会话最后一条消息正文 */
    private String lastContent;

    /** 该会话最后一条消息时间 */
    private OffsetDateTime lastAt;

    /** 对端发给我且未读的条数 */
    private Long unread;

    /**
     * 该会话最后一条消息是不是我自己发的。
     *
     * <p>前端「新私信弹窗」靠它区分方向：只有对端发来消息才弹，
     * 否则自己发出去的消息也会被当成「对方给我发消息」而误弹窗。</p>
     */
    private Boolean lastFromMe;
}
