package com.ojtime.web.tool.dto;

import lombok.Data;

/**
 * 新建 / 更新站点工具请求体。
 *
 * <p>创建时 {@code name / url} 必填；更新时字段全可选，仅更新非 null 字段。</p>
 */
@Data
public class SiteToolUpsertRequest {

    /** 完整名称（≤64 字符） */
    private String name;

    /** 短名称（≤16 字符，可空） */
    private String shortName;

    /** 地址（≤512 字符，须 http/https） */
    private String url;

    /** 简介（≤255 字符，可空） */
    private String description;

    /** 排序权重（≥0） */
    private Integer sort;

    /** 是否启用 */
    private Boolean enabled;
}
