package com.ojtime.web.role.dto;

import lombok.Data;

import java.util.List;

/**
 * 某用户的角色查询结果（阶段31）。
 */
@Data
public class UserRolesVO {

    private Long userId;

    private List<RoleBriefVO> roles;

    /** 角色 id 列表（便捷）。 */
    private List<Long> roleIds;

    /** 是否站点所有者（阶段32）：前端据此禁用角色分配入口。 */
    private Boolean isOwner;

    /** 是否系统账号（阶段194）；前端据此显示「系统账号」标签并禁用相关入口。 */
    private Boolean isSystem;
}
