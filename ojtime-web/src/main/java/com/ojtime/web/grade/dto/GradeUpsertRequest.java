package com.ojtime.web.grade.dto;

import lombok.Data;

/**
 * 年级字典新建 / 编辑请求体（阶段49）。字段可选，更新时仅写非 null 字段。
 */
@Data
public class GradeUpsertRequest {

    /** 年级名（必填，唯一） */
    private String name;

    /** 展示排序（可选，默认 0） */
    private Integer sort;

    /** 是否启用（可选，默认 true） */
    private Boolean enabled;
}
