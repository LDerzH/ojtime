package com.ojtime.web.role.dto;

import lombok.Data;

import java.util.List;

/**
 * 新建 / 编辑角色请求（阶段31）。
 *
 * <p>阶段34：不再有内置角色限制，所有角色均可改名称 / 描述 / 排序 / 授予权限 / 排除权限。</p>
 */
@Data
public class RoleUpsertRequest {

    /** 角色名（唯一，<=32；阶段34 起内置角色亦可改）。 */
    private String name;

    /** 描述（<=255，可空）。 */
    private String description;

    /** 权限点集合（自由组合，须为 {@link com.ojtime.web.auth.perm.PermKeys} 中存在的点）。 */
    private List<String> permissions;

    /** 展示排序（可空，默认 0）。 */
    private Integer sort;
}
