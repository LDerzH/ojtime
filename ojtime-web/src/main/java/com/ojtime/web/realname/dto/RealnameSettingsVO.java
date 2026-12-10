package com.ojtime.web.realname.dto;

import lombok.Data;

/**
 * 实名三态角色绑定设置 VO（阶段49）。
 */
@Data
public class RealnameSettingsVO {

    /** 未提交 / 已拒绝 时挂的角色 id */
    private Long unverifiedRoleId;
    private String unverifiedRoleName;

    /** 待审核 时挂的角色 id */
    private Long pendingRoleId;
    private String pendingRoleName;

    /** 已通过 时挂的角色 id（默认内置「学生」） */
    private Long approvedRoleId;
    private String approvedRoleName;
}
