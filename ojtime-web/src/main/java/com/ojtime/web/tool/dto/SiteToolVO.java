package com.ojtime.web.tool.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 站点工具视图对象（公开列表 / 管理列表共用）。 */
@Data
public class SiteToolVO {

    private Long id;

    private String name;

    /** 短名称；为空时前端回退到 name */
    private String shortName;

    private String url;

    private String description;

    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
