package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 商城兑换订单。
 *
 * <p>状态：{@code PENDING}（待处理）/{@code DONE}（已处理）/{@code CANCELLED}（已取消）。
 * 阶段60 起支持「徽章类商品」：{@code badge_auto} 兑换即发（直接 {@code DONE}），
 * {@code badge_custom} 需审核（{@code grant_status} 跟踪审核结果）。</p>
 */
@Data
@TableName("shop_order")
public class ShopOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long goodsId;

    /** 兑换时商品名快照 */
    private String goodsName;

    /** 本次实付（单价 * 数量） */
    private Integer priceCost;

    private Integer quantity;

    private String status;

    /**
     * 下单时的商品发放类型快照（阶段60）：{@code none / badge_auto / badge_custom}。
     * 快照避免商品被编辑 / 删除后订单语义丢失。
     */
    private String grantType;

    /**
     * 定制徽章审核状态（阶段60，仅 {@code badge_custom} 有意义）：
     * {@code PENDING_REVIEW} 待审核 / {@code APPROVED} 已通过 / {@code REJECTED} 已驳回；
     * 普通商品为空。
     */
    private String grantStatus;

    /**
     * 学生提交的定制内容（JSON 文本）：
     * {@code { name, icon, fontSize, bold, bgColor, textColor, description }}。
     */
    private String customStyle;

    /** 驳回理由（仅 badge_custom 被驳回时非空） */
    private String rejectReason;

    /** 审核人 user id（通过 / 驳回时记录） */
    private Long reviewedBy;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    private OffsetDateTime createdAt;
}
