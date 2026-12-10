package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 逐人授予/收回结果项。
 */
@Data
public class BadgeGrantItemVO {

    private String username;

    /** 是否成功（幂等场景下「已拥有/未拥有」也算成功处理） */
    private boolean ok;

    /** 结果说明（已授予 / 已拥有 / 已收回 / 未拥有 / 用户不存在） */
    private String message;
}
