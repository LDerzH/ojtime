package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 会话详情（GET /api/messages/conversations/{id}）。 */
@Data
public class ConversationDetailVO {

    private Long id;

    /** direct / group */
    private String type;

    private String title;

    private Long ownerId;

    private OffsetDateTime createdAt;

    private OffsetDateTime lastMessageAt;

    /** 我在该会话的角色：owner=群主 member=普通成员 */
    private String myRole;

    private List<ConversationMemberVO> members = new ArrayList<>();
}
