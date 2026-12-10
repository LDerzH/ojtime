package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 管理页徽章视图：徽章定义 + 是否内置 + 获得人数。
 *
 * <p>{@code builtin} 为 true 的徽章（内置 7 枚）禁止删除，但可编辑 display/名称等。</p>
 */
@Data
public class AdminBadgeVO {

    private String key;

    private String name;

    private String description;

    private String icon;

    /** 挂在用户名后的展示文本；为空时前端回退显示 name */
    private String display;

    private Integer sort;

    // ------- 自定义样式（阶段60） -------

    private String bgColor;

    private String textColor;

    private Integer fontSize;

    private Boolean bold;

    /** 是否内置（内置不可删除） */
    private Boolean builtin;

    /** 获得人数 */
    private Long awardedCount;
}
