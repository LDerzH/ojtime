package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 会话列表行（GET /api/messages/conversations）。
 *
 * <p>单聊与群聊混排，按 lastAt 倒序。单聊时 other* 字段为对端用户信息；
 * 群聊时 title 为群名、memberCount 为群成员数。</p>
 */
@Data
public class ConversationVO {

    private Long id;

    /** direct / group */
    private String type;

    /** 群名（单聊为 null） */
    private String title;

    /** 群主 users.id（单聊为 null） */
    private Long ownerId;

    /** 成员数（单聊恒为 2） */
    private Long memberCount;

    /** 最后一条消息摘要（文件消息已在 SQL 层转为「[文件] 文件名」） */
    private String lastContent;

    /** 最后一条消息时间（同会话 lastMessageAt） */
    private OffsetDateTime lastAt;

    /** 最后一条消息发送者 */
    private Long lastFromId;

    /** 最后一条消息是不是我自己发的 */
    private Boolean lastFromMe;

    /** 我的未读数（单聊按 read_at，群聊按成员 last_read_at） */
    private Long unread;

    // ---- 单聊对端信息（群聊为 null） ----
    private Long otherUserId;

    private String otherUsername;

    private String otherRealname;
}
