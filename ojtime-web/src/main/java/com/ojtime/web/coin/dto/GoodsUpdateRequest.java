package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 更新商品请求体（字段全可选）。
 */
@Data
public class GoodsUpdateRequest {

    private String name;

    private String description;

    private Integer price;

    private Long stock;

    private String picUrl;

    private Boolean isPublished;

    /** 发放类型：none / badge_auto / badge_custom（不传则不修改） */
    private String grantType;

    /** grant_type=badge_auto 时关联的徽章 key（不传则不修改） */
    private String badgeKey;
}
