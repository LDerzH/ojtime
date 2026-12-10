package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 申请换绑邮箱请求体（151 · {@code POST /api/auth/email/change-request}）。
 *
 * <p>需登录；{@code password} 为当前登录密码（二次确认，防他人代操作）。</p>
 */
@Data
public class EmailChangeRequest {

    /** 目标新邮箱（必填）。 */
    private String newEmail;

    /** 当前登录密码（明文，仅用于校验，不落日志/审计）。 */
    private String password;
}
