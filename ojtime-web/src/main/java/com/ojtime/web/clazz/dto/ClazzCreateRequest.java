package com.ojtime.web.clazz.dto;

import lombok.Data;

/**
 * 创建班级请求体。
 */
@Data
public class ClazzCreateRequest {

    private String name;

    private String description;

    /** 所属年级 id（阶段49；可选） */
    private Long gradeId;
}
