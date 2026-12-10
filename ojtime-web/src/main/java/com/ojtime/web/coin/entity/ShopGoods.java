package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 商城商品。stock = -1 表示无限库存。
 */
@Data
@TableName("shop_goods")
public class ShopGoods {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String description;

    /** 单价（哇点） */
    private Integer price;

    /** 库存，-1 表示无限（BIGINT，容纳超大库存） */
    private Long stock;

    private String picUrl;

    private Boolean isPublished;

    /**
     * 发放类型（阶段60）：
     * <ul>
     *   <li>{@code none} 普通商品，人工发放（订单 PENDING）</li>
     *   <li>{@code badge_auto} 指定徽章，兑换即自动授予 {@link #badgeKey} 徽章（订单 DONE）</li>
     *   <li>{@code badge_custom} 专属定制徽章，需管理员审核（订单 PENDING + 待审核）</li>
     * </ul>
     */
    private String grantType;

    /** {@code grant_type=badge_auto} 时指向 {@code badge.key} */
    private String badgeKey;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
