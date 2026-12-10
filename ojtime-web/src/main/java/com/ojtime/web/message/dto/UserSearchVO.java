package com.ojtime.web.message.dto;

import lombok.Data;

/** 用户搜索结果（GET /api/users/search、GET /api/users/staff）。 */
@Data
public class UserSearchVO {

    private Long id;

    private String username;

    private String realname;
}
