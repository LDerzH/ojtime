package com.ojtime.web.link.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 友情链接视图对象（公开列表 / 后台列表共用）。 */
@Data
public class FriendLinkVO {

    private Long id;

    private String name;

    private String url;

    private String description;

    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;
}
