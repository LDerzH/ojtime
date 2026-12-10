package com.ojtime.web.role.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 角色（阶段31）。字段与 schema-stage31-role.sql 保持一致。
 *
 * <p>{@code permissions} 为该角色的权限点集合，存 JSON 数组文本
 * （如 {@code ["problem.create","problem.tag"]}）。</p>
 *
 * <p>{@code builtin=true} 的内置角色（学生/教师/管理员）在迁移时由
 * {@link com.ojtime.web.auth.perm.RolePermissions} 代码常量初始化。<b>阶段34 起该标记仅作信息展示</b>，
 * 内置角色同样可自由编辑（名称/描述/排序/授予权限/排除权限）与删除。</p>
 */
@Data
@TableName("role")
public class Role {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 角色名（唯一，<=32） */
    private String name;

    /** 描述（可空，<=255） */
    private String description;

    /** 权限点集合：JSON 数组文本 */
    private String permissions;

    /** 内置角色标记（阶段34：仅作信息展示，不再限制编辑/删除） */
    private Boolean builtin;

    /** 展示排序，越小越靠前 */
    private Integer sort;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
