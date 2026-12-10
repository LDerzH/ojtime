package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/** 禁言记录行（禁言返回 / 管理列表）。 */
@Data
public class MuteRowVO {

    private Long id;

    private Long userId;

    /** 被禁言用户名 */
    private String username;

    /** 禁言范围（已解析为数组） */
    private List<String> scope;

    private String reason;

    /** 操作人 users.id */
    private Long mutedBy;

    /** 操作人用户名 */
    private String mutedByName;

    private OffsetDateTime mutedAt;

    /** 到期时间（NULL=永久） */
    private OffsetDateTime expiresAt;

    private boolean active;

    private OffsetDateTime liftedAt;

    private Long liftedBy;

    private String liftedByName;

    /** 来源：system=系统自动（如敏感词触发） manual=人工操作 */
    private String source;
}
