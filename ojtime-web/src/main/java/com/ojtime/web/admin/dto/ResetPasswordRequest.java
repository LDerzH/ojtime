package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 管理员重置他人密码请求体（PUT /api/admin/users/{id}/password）。
 *
 * <p>管理员无需提供原密码；新密码至少 6 位（与注册一致）。密码字段不写日志、不回显。</p>
 */
@Data
public class ResetPasswordRequest {

    /** 新密码（至少 6 位） */
    private String newPassword;
}
