package com.ojtime.web.profile.dto;

import lombok.Data;

/**
 * 个人页徽章项（{@code GET /api/users/{id}/profile} 的 badges / displayedBadges 元素）。
 *
 * <p>字段与前端名字旁徽章展示一致；{@code displayed=true} 表示该用户当前佩戴中。</p>
 */
@Data
public class ProfileBadgeVO {

    private String key;

    private String name;

    private String description;

    /** Element Plus 图标名（见前端 BadgeIcon.vue，未命中回退原始文本） */
    private String icon;

    /** 挂在用户名后的展示文本；为空时前端回退显示 name */
    private String display;

    // ------- 自定义样式（阶段60；普通内置徽章为空 → 前端按默认样式渲染） -------

    private String bgColor;

    private String textColor;

    private Integer fontSize;

    private Boolean bold;

    /** 是否佩戴中 */
    private Boolean displayed;
}
