package com.ojtime.web.coin.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 管理端商城订单视图对象（阶段13 补全：发放 / 核销）。
 *
 * <p>较学生侧 {@link OrderVO} 额外带下单用户信息（id + 用户名），供管理端列表展示。</p>
 */
@Data
public class AdminOrderVO {

    private Long id;

    /** 下单用户 id */
    private Long userId;

    /** 下单用户名（join users；用户被删时为 null） */
    private String username;

    private Long goodsId;

    private String goodsName;

    private Integer quantity;

    /** 本次实付（单价 * 数量） */
    private Integer priceCost;

    private String status;

    /** 发放类型（阶段60）：none / badge_auto / badge_custom */
    private String grantType;

    /** 定制徽章审核状态（阶段60）：PENDING_REVIEW / APPROVED / REJECTED；普通商品为空 */
    private String grantStatus;

    /** 学生提交的定制内容（仅 badge_custom 非空；供审核预览） */
    private CustomBadgeStyle customStyle;

    /** 驳回理由（仅 badge_custom 被驳回时非空） */
    private String rejectReason;

    /** 审核人 user id */
    private Long reviewedBy;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    private OffsetDateTime createdAt;
}
