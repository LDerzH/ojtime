package com.ojtime.web.banner.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 横幅视图对象（公开列表 / 后台列表共用）。
 */
@Data
public class BannerVO {

    private Long id;
    private Long campusId;

    private String title;

    private String imageUrl;

    private String linkUrl;

    private Integer sort;

    private Boolean enabled;

    /** 上线时间（可空） */
    private OffsetDateTime startAt;

    /** 下线时间（可空） */
    private OffsetDateTime endAt;

    private OffsetDateTime createdAt;
}
