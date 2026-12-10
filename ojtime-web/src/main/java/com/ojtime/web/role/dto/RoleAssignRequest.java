package com.ojtime.web.role.dto;

import lombok.Data;

import java.util.List;

/**
 * 给用户全量设置角色（阶段31）：body: { "roleIds": [1,2] }。
 */
@Data
public class RoleAssignRequest {

    /** 角色 id 全量覆盖列表（传空数组 = 清空该用户所有角色 → 回退档位映射）。 */
    private List<Long> roleIds;
}
