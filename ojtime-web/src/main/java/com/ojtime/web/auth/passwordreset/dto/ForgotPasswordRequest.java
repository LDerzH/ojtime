package com.ojtime.web.auth.passwordreset.dto;

import lombok.Data;

/**
 * 忘记密码请求体：{@code {email}}。
 */
@Data
public class ForgotPasswordRequest {

    /** 注册邮箱（大小写不敏感） */
    private String email;
}
