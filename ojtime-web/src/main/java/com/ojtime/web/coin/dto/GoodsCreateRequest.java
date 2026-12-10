package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 创建商品请求体。
 */
@Data
public class GoodsCreateRequest {

    /** 名称，必填（≤100 字符） */
    private String name;

    private String description;

    /** 单价（哇点），必填，>= 1 */
    private Integer price;

    /** 库存，缺省 -1（无限） */
    private Long stock;

    private String picUrl;

    /** 是否上架，缺省 true */
    private Boolean isPublished;

    /** 发放类型：none（缺省，普通）/ badge_auto（指定徽章，兑换即发）/ badge_custom（专属定制，需审核） */
    private String grantType;

    /** grant_type=badge_auto 时必填，关联徽章 key */
    private String badgeKey;
}
