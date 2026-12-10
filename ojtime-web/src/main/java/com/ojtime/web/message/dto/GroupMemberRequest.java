package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.List;

/** 群成员操作请求体（拉人进群），仅站长本人可调。 */
@Data
public class GroupMemberRequest {

    /** 要拉入的用户 users.id 列表 */
    private List<Long> userIds;
}
