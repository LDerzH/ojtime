package com.ojtime.web.badge.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 徽章视图对象。
 *
 * <p>同时用于「全部定义 + 我是否获得」（obtained / awardedAt）与「某用户已获徽章」两种场景：
 * 前者 obtained 由当前登录态决定，后者恒为 true。</p>
 */
@Data
public class BadgeVO {

    private String key;

    private String name;

    private String description;

    private String icon;

    /** 挂在用户名后的展示文本；为空时前端回退显示 name */
    private String display;

    private Integer sort;

    // ------- 自定义样式（阶段60；普通内置徽章为空 → 前端按默认样式渲染） -------

    private String bgColor;

    private String textColor;

    private Integer fontSize;

    private Boolean bold;

    /** 是否已获得（未登录查询 /api/badges 时恒为 false） */
    private Boolean obtained;

    /** 是否佩戴中（名字旁展示） */
    private Boolean displayed;

    /** 获得时间（未获得为 null） */
    private OffsetDateTime awardedAt;
}
