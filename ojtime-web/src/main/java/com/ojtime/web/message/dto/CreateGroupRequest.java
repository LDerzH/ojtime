package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.List;

/** 建群请求体（POST /api/messages/groups），仅站长本人可调。 */
@Data
public class CreateGroupRequest {

    /** 群名（1~50 字） */
    private String title;

    /** 初始成员 users.id（站长本人自动入群，无需重复传） */
    private List<Long> memberIds;
}
