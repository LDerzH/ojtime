package com.ojtime.web.role.dto;

import lombok.Data;

/**
 * 角色绑定人数（group by 结果行）。
 */
@Data
public class RoleCountRow {

    private Long roleId;

    private Long cnt;
}
