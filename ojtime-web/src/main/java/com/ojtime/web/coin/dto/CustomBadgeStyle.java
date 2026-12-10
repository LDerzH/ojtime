package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 专属定制徽章的自定义内容（阶段60）。
 *
 * <p>既是「学生提交定制内容」{@code POST /api/shop/orders/{id}/custom} 的请求体，
 * 也是订单 {@code custom_style}（JSON 文本）反序列化后的视图对象。</p>
 *
 * <p><b>丙方案</b>：不做字体族，只做「字号 + 加粗」。</p>
 */
@Data
public class CustomBadgeStyle {

    /** 徽章名称（文字） */
    private String name;

    /** 图标（Element Plus 图标名，见前端 BadgeIcon.vue） */
    private String icon;

    /** 字号（px） */
    private Integer fontSize;

    /** 是否加粗 */
    private Boolean bold;

    /** 背景色（#RGB / #RRGGBB） */
    private String bgColor;

    /** 文字颜色（#RGB / #RRGGBB） */
    private String textColor;

    /** 描述 */
    private String description;
}
