package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 修改用户名请求体（145）。
 *
 * <p>自助改名 {@code POST /api/auth/rename} 与管理员改名
 * {@code PUT /api/admin/users/{id}/rename} 共用。</p>
 */
@Data
public class RenameUsernameRequest {

    /** 新用户名（3~32 位字母 / 数字 / 下划线；必填）。 */
    private String newUsername;
}
