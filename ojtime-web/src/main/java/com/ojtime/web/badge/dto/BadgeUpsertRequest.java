package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 新建/编辑徽章请求体。
 *
 * <p>新建时 {@code key} 必填（{@code ^[a-z0-9_]+$}、唯一）；编辑时 {@code key} 由路径给出、不可改。</p>
 */
@Data
public class BadgeUpsertRequest {

    /** 徽章 key（仅新建时生效；字母数字下划线，唯一） */
    private String key;

    private String name;

    private String description;

    /** Element Plus 图标名（或 emoji） */
    private String icon;

    /** 挂名展示文本；留空则回退显示 name */
    private String display;

    private Integer sort;

    // ------- 自定义样式（阶段60，可选；均为 null 时不改回默认样式） -------

    /** 背景色（#RGB / #RRGGBB） */
    private String bgColor;

    /** 文字 / 图标颜色（#RGB / #RRGGBB） */
    private String textColor;

    /** 字号（px，建议 10~48） */
    private Integer fontSize;

    /** 是否加粗 */
    private Boolean bold;
}
