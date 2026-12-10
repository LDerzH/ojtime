package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 精简徽章视图（名字旁展示用）：只含 tooltip 所需字段。
 */
@Data
public class BadgeLiteVO {

    private String key;

    private String name;

    private String description;

    private String icon;

    /** 挂在用户名后的展示文本；为空时前端回退显示 name */
    private String display;

    // ------- 自定义样式（阶段60；普通内置徽章为空 → 前端按默认样式渲染） -------

    private String bgColor;

    private String textColor;

    private Integer fontSize;

    private Boolean bold;
}
