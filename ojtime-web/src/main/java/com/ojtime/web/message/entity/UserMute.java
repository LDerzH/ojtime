package com.ojtime.web.message.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户禁言记录（阶段99）。字段与 schema-stage99-pm-moderate.sql 的 user_mute 表一致。
 *
 * <p>一个用户可以有多条记录（不同时间 / 不同范围）；「当前生效」= {@code active=true}
 * 且（{@code expires_at} 为空 或 {@code expires_at > now()}）。</p>
 */
@Data
@TableName("user_mute")
public class UserMute {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 被禁言用户 users.id */
    private Long userId;

    /** 禁言范围（JSON 数组文本，如 ["post","record","pm"]） */
    private String scope;

    /** 原因（可空） */
    private String reason;

    /** 操作人 users.id */
    private Long mutedBy;

    /** 禁言时间 */
    private OffsetDateTime mutedAt;

    /** 到期时间（NULL=永久） */
    private OffsetDateTime expiresAt;

    /** 解除时间（NULL=未解除） */
    private OffsetDateTime liftedAt;

    /** 解除操作人 users.id（NULL=未解除） */
    private Long liftedBy;

    /** 是否生效（解除 / 到期后置 false） */
    private Boolean active;
}
