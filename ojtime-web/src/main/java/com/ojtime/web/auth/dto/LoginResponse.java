package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 登录响应体：accessToken + 用户基础信息。
 */
@Data
public class LoginResponse {

    private String accessToken;

    private Long id;

    private String username;

    /** <b>兼容字段（已无语义）</b>：0=学生 10=教师 100=管理员。权限完全由角色权限点决定。 */
    private Integer permission;

    public LoginResponse() {
    }

    public LoginResponse(String accessToken, Long id, String username, Integer permission) {
        this.accessToken = accessToken;
        this.id = id;
        this.username = username;
        this.permission = permission;
    }
}
