package com.ojtime.web.coin.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 商城商品视图对象。
 */
@Data
public class GoodsVO {

    private Long id;

    private String name;

    private String description;

    /** 单价（哇点） */
    private Integer price;

    /** 库存，-1 表示无限 */
    private Long stock;

    private String picUrl;

    private Boolean isPublished;

    /** 发放类型：none（普通）/ badge_auto（指定徽章，兑换即发）/ badge_custom（专属定制，需审核） */
    private String grantType;

    /** grant_type=badge_auto 时关联的徽章 key */
    private String badgeKey;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
