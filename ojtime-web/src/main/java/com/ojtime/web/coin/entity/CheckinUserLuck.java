package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 站长设置：用户运势绑定（指定某用户固定/一次性运势）。
 *
 * <p>仅站点所有者可维护。自定义运势随绑定走（名称/颜色/描述），不进入随机池。</p>
 */
@Data
@TableName("checkin_user_luck")
public class CheckinUserLuck {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 运势档位值：0~6 用内置档；>=100 为自定义 */
    private Integer tierValue;

    private String tierName;

    private String tierColor;

    private String tierDesc;

    /** PERMANENT（永久）/ ONCE（仅指定日期） */
    private String mode;

    /** mode=ONCE 时生效日期；PERMANENT 为 null */
    private LocalDate targetDate;

    private Boolean enabled;

    private String remark;

    private Long createdBy;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
