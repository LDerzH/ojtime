package com.ojtime.web.auth.passwordreset.dto;

import lombok.Data;

/**
 * 重置密码请求体：{@code {token, newPassword}}。
 *
 * <p>明文 token（来自邮件链接）与明文新密码均不写日志。</p>
 */
@Data
public class ResetPasswordRequest {

    /** 邮件链接中的明文 token */
    private String token;

    /** 新密码（明文，不写日志） */
    private String newPassword;
}
