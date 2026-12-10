package com.ojtime.web.badge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户已获徽章。字段与 schema-stage20-badge.sql 保持一致。
 *
 * <p>(user_id, badge_key) 唯一，授予用 INSERT ... ON CONFLICT DO NOTHING 保证幂等。</p>
 */
@Data
@TableName("user_badge")
public class UserBadge {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String badgeKey;

    /** 是否佩戴中（名字旁展示） */
    private Boolean displayed;

    private OffsetDateTime awardedAt;
}
