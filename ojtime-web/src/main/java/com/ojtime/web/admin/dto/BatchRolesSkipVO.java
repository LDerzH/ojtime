package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量设置角色：被跳过的用户（阶段42）。
 *
 * <p>典型场景：站点所有者（{@code is_owner=true}，LDerzH / admin）不可被批量改角色；
 * 或 userId 对应用户已不存在。被跳过的用户角色保持不变，并在返回中明确标注。</p>
 */
@Data
public class BatchRolesSkipVO {

    private Long userId;

    /** 用户名（用户不存在时为 null）。 */
    private String username;

    /** 跳过原因。 */
    private String reason;
}
