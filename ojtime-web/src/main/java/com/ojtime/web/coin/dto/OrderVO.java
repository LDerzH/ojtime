package com.ojtime.web.coin.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 商城订单视图对象。
 */
@Data
public class OrderVO {

    private Long id;

    private Long goodsId;

    private String goodsName;

    /** 本次实付（单价 * 数量） */
    private Integer priceCost;

    private Integer quantity;

    private String status;

    /** 发放类型（阶段60）：none / badge_auto / badge_custom */
    private String grantType;

    /** 定制徽章审核状态（阶段60）：PENDING_REVIEW / APPROVED / REJECTED；普通商品为空 */
    private String grantStatus;

    /** 学生提交的定制内容（仅 badge_custom 非空） */
    private CustomBadgeStyle customStyle;

    /** 驳回理由（仅 badge_custom 被驳回时非空） */
    private String rejectReason;

    private OffsetDateTime createdAt;
}
