package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 佩戴徽章内部投影（Mapper 直出，再按 user_id 分组）。
 */
@Data
public class UserBadgeLite {

    private Long userId;

    private String key;

    private String name;

    private String description;

    private String icon;

    private String display;

    // ------- 自定义样式（阶段60） -------

    private String bgColor;

    private String textColor;

    private Integer fontSize;

    private Boolean bold;

    private Integer sort;
}
