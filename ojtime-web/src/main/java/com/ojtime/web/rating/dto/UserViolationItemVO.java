package com.ojtime.web.rating.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 单条违规事件的当前扣分视图（信息架构重构 B 批，只读）。
 *
 * <p>不写库、不触发重算：实时按现行衰减参数计算该事件「衰减后的当前扣分」。</p>
 */
@Data
public class UserViolationItemVO {
    /** 事件类型：sensitiveText / sensitiveImage / mute / report */
    private String type;
    /** 来源 / 原因说明 */
    private String reason;
    /** 事件发生时间 */
    private OffsetDateTime eventTime;
    /** 原始单次扣分单价（现行配置） */
    private Double originalPenalty;
    /** 衰减后的当前扣分 */
    private Double currentPenalty;
    private String triggerLocation;
}
