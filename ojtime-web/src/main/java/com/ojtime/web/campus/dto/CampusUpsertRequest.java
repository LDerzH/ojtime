package com.ojtime.web.campus.dto;

import lombok.Data;

/**
 * 校区新建 / 编辑请求体。更新时仅写非 null 字段。
 */
@Data
public class CampusUpsertRequest {

    /** 校区名（必填，唯一） */
    private String name;

    /** 简短代号（可选） */
    private String code;

    /** 展示排序（可选，默认 0） */
    private Integer sort;

    /** 是否启用（可选，默认 true） */
    private Boolean enabled;

    /** OIerDb 获奖数据匹配校名（换行/逗号分隔，可选） */
    private String oierSchools;
}
