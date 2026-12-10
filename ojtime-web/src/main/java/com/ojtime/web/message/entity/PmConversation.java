package com.ojtime.web.message.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 私信会话（单聊 direct / 群聊 group）。
 *
 * <p>字段与 schema-pm-group.sql 保持一致。单聊会话 title/owner_id 恒为空；
 * 群聊 owner_id 为建群的站长本人。</p>
 */
@Data
@TableName("pm_conversation")
public class PmConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** direct / group */
    private String type;

    /** 群名（单聊为 null） */
    private String title;

    /** 群主 users.id（单聊为 null） */
    private Long ownerId;

    private OffsetDateTime createdAt;

    /** 最后一条消息时间（会话列表排序用，由写消息链路维护） */
    private OffsetDateTime lastMessageAt;

    /** 软删标记（预留） */
    private Boolean deleted;
}
