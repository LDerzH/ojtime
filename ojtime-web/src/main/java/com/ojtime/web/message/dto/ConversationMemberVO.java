package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 会话成员行（会话详情内）。 */
@Data
public class ConversationMemberVO {

    private Long userId;

    private String username;

    private String realname;

    /** owner=群主 member=普通成员 */
    private String role;

    private OffsetDateTime joinedAt;

    private OffsetDateTime lastReadAt;

    private Boolean muted;
}
