package com.ojtime.web.clazz.dto;

import lombok.Data;

/**
 * 更新班级请求体。字段可选，仅更新传入的非 null 字段。
 */
@Data
public class ClazzUpdateRequest {

    private String name;

    private String description;

    /** 所属年级 id（阶段49；可选，传 0 表示清空年级） */
    private Long gradeId;

}
