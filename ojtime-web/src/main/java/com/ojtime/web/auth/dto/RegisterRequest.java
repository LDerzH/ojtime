package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 注册请求体。
 */
@Data
public class RegisterRequest {

    /** 用户名（3-32 位） */
    private String username;

    /** 密码（至少 6 位） */
    private String password;

    /** 邮箱（必填，唯一；大小写不敏感。阶段36） */
    private String email;

    /** 真实姓名（可选） */
    private String realname;

    /** 学校（可选） */
    private String school;
}
