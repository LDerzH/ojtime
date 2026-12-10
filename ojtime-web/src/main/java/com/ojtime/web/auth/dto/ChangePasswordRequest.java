package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 自助修改密码请求体（POST /api/auth/change-password）。
 *
 * <p>需登录态；{@code oldPassword} 必须与当前密码一致，校验逻辑与登录共用
 * （兼容 Hydro PBKDF2 老账号）。密码字段不写日志、不回显。</p>
 */
@Data
public class ChangePasswordRequest {

    /** 原密码 */
    private String oldPassword;

    /** 新密码（至少 6 位） */
    private String newPassword;
}
