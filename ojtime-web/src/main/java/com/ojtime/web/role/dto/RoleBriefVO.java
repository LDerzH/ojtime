package com.ojtime.web.role.dto;

import lombok.Data;

/**
 * 角色简介（id + 名称），用于用户列表 / 用户角色查询返回。
 */
@Data
public class RoleBriefVO {

    private Long id;

    private String name;
}
