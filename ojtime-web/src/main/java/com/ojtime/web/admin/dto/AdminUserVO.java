package com.ojtime.web.admin.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 学生名册列表项 VO（阶段25；阶段31 增加角色）。
 */
@Data
public class AdminUserVO {

    private Long id;

    private String username;

    private String realname;

    /** 文化课班级（行政班，自由文本；可空）。 */
    private String cultureClass;

    /** 实名认证状态（阶段49）：0=未提交 1=待审核 2=已通过 3=已拒绝 */
    private Integer realnameStatus;

    /** 年级（可空，旧文本字段，已停用） */
    private String grade;

    /** 年级 id（阶段49，引用 grade；可空） */
    private Long gradeId;

    /** <b>兼容字段（已无语义）</b>：0=学生 10=教师 100=管理员；权限以真实角色为准 */
    private Integer permission;

    /** 站点所有者（阶段32；阶段194 仅 LDerzH）：前端展示「站点所有者」标记，角色分配入口对其禁用 */
    private Boolean isOwner;

    /** 系统账号（阶段194；admin）：前端展示「系统账号」标记，权限与保护同 owner */
    private Boolean isSystem;

    /** 是否教师/管理员身份（持 identity.teacher/admin 权限点；阶段96）：名册内该用户班级不可编辑 */
    private Boolean isStaff;

    /** 是否为教师/管理员身份（identity.teacher / identity.admin）：用于「无年级」等身份判定 */
    private Boolean isTeacher;

    /** 0 正常 1 禁用 */
    private Integer status;

    private OffsetDateTime createdAt;

    /** 所属校区 id（多校区 R7；名册可改） */
    private Long campusId;

    /** 所属校区名称（多校区 R7，展示用） */
    private String campusName;

    /** 所属班级 id 列表（批量查询，避免 N+1） */
    private List<Long> clazzIds = new ArrayList<>();

    /** 所属班级名称列表（与 clazzIds 一一对应） */
    private List<String> clazzNames = new ArrayList<>();

    /** 角色列表（阶段31；批量查询，避免 N+1） */
    private List<com.ojtime.web.role.dto.RoleBriefVO> roles = new ArrayList<>();
}
