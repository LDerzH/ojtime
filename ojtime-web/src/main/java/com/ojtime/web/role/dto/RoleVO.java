package com.ojtime.web.role.dto;

import lombok.Data;

/**
 * 角色列表项 / 详情（阶段31）。
 */
@Data
public class RoleVO {

    private Long id;

    private String name;

    private String description;

    /** 权限点集合（解析后的数组）。 */
    private java.util.List<String> permissions;

    /** 权限点数量（便于列表展示）。 */
    private Integer permissionCount;

    /** 绑定用户数。 */
    private Long userCount;

    /** 内置角色标记（阶段34：仅作信息展示，不再限制编辑/删除）。 */
    private Boolean builtin;

    private Integer sort;

    private java.time.OffsetDateTime createdAt;

    private java.time.OffsetDateTime updatedAt;
}
