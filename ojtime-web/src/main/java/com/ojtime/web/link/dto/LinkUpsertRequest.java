package com.ojtime.web.link.dto;

import lombok.Data;

/**
 * 新建 / 更新友情链接请求体。
 *
 * <p>创建时 {@code name / url} 必填；更新时字段全可选，仅更新非 null 字段。</p>
 */
@Data
public class LinkUpsertRequest {

    /** 站点名称（≤128 字符） */
    private String name;

    /** 站点地址（≤512 字符） */
    private String url;

    /** 简介，可空（≤255 字符） */
    private String description;

    /** 排序权重（≥0），缺省 0 */
    private Integer sort;

    /** 是否启用，缺省 true */
    private Boolean enabled;
}
