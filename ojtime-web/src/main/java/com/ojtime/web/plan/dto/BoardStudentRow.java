package com.ojtime.web.plan.dto;

import lombok.Data;

/** 看板班级成员投影（clazz_member JOIN users）。 */
@Data
public class BoardStudentRow {

    private Long userId;

    private String username;

    private String realname;

    /** users.status：0=正常 1=禁用（看板原样返回，前端可置灰）。 */
    private Integer status;
}
