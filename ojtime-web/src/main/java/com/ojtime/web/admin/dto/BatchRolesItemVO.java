package com.ojtime.web.admin.dto;

import com.ojtime.web.role.dto.RoleBriefVO;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量设置角色：单个用户的结果明细（阶段42）。
 */
@Data
public class BatchRolesItemVO {

    private Long userId;

    private String username;

    /** 该用户处理后的最终角色（含原保留的角色）。 */
    private List<RoleBriefVO> roles = new ArrayList<>();

    /** 本次新增的角色。 */
    private List<RoleBriefVO> added = new ArrayList<>();

    /** 本次移除的角色（replace 模式下被覆盖掉的原角色）。 */
    private List<RoleBriefVO> removed = new ArrayList<>();
}
