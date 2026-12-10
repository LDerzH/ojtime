package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 我的兑换券视图（学生端）。
 */
@Data
public class MyCouponVO {

    private Long id;

    /** 绑定的商品 id */
    private Long goodsId;

    private String goodsName;

    /** 来源说明 */
    private String source;

    private String note;

    /** 过期时间；null = 永久有效 */
    private java.time.OffsetDateTime expiresAt;

    /** 是否已过期（服务端算好，前端直接用） */
    private Boolean expired;
}
