package com.ojtime.web.message.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 会话成员。唯一键 (conversation_id, user_id) 由数据库约束保证。
 *
 * <p>{@link #lastReadAt} 用于群聊未读判定（消息 created_at 晚于该时间即未读）；
 * 单聊未读仍以 {@code pm_message.read_at} 为准。</p>
 */
@Data
@TableName("pm_conversation_member")
public class PmConversationMember {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long userId;

    private OffsetDateTime joinedAt;

    private OffsetDateTime lastReadAt;

    /** 免打扰（预留） */
    private Boolean muted;
}
