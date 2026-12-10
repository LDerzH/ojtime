package com.ojtime.web.role.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 用户-角色关联（阶段31）。主键为 (user_id, role_id) 复合主键。
 *
 * <p>一个用户可拥有多个角色，其最终权限 = 所有角色的权限点并集。</p>
 */
@Data
@TableName("user_role")
public class UserRole {

    private Long userId;

    private Long roleId;
}
