package com.ojtime.web.coin.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 管理端批量发券请求。
 *
 * <p>给一批学生发放指定商品的兑换券（免费兑换一次）。</p>
 */
@Data
public class GrantCouponRequest {

    /** 目标商品 id（券只能用于该商品） */
    private Long goodsId;

    /** 学生 id 列表（可多选） */
    private List<Long> userIds;

    /** 来源说明（必填，如「2026秋 ID4-13 免费定制」），用于审计追溯 */
    private String source;

    /** 备注 */
    private String note;

    /** 过期时间；null = 永久有效 */
    private OffsetDateTime expiresAt;
}
