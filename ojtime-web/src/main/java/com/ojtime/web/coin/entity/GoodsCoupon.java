package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 商品兑换券（福利券）通用机制。
 *
 * <p>持有一张 {@code goods_coupon} 的学生，在兑换其绑定的 {@code goods_id} 商品时
 * <b>不扣哇点</b>（订单 {@code price_cost = 0}），券随即标记为已使用。
 * 订单取消时若该单用了券，券自动归还（{@code used=false}）。</p>
 *
 * <p>用途：活动奖励、补偿、教练特批等「免费兑换某商品一次」的场景。
 * 券按 {@code goods_id} 绑定，新增商品无需改代码。</p>
 */
@Data
@TableName("goods_coupon")
public class GoodsCoupon {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 持券学生 */
    private Long userId;

    /** 绑定的商品 id（只能用于该商品） */
    private Long goodsId;

    /** 来源说明（如「2026秋 ID4-13 免费定制」），用于审计 */
    private String source;

    /** 备注 */
    private String note;

    /** 是否已使用 */
    private Boolean used;

    /** 使用后关联的订单 id */
    private Long usedOrderId;

    /** 使用时间 */
    private OffsetDateTime usedAt;

    /** 过期时间；null 表示永久有效 */
    private OffsetDateTime expiresAt;

    /** 发放操作人 */
    private Long createdBy;

    private OffsetDateTime createdAt;
}
