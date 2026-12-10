package com.ojtime.web.coin.dto;

/**
 * 用户运势绑定请求体（新增/编辑通用）。
 *
 * @param userId    目标用户 id
 * @param tierValue 档位值：0~6 内置；>=100 自定义
 * @param tierName  运势名称（必填）
 * @param tierColor 颜色 hex（可选）
 * @param tierDesc  文案（可选）
 * @param mode      PERMANENT | ONCE
 * @param targetDate mode=ONCE 时必填，格式 yyyy-MM-dd
 * @param enabled   是否启用（null 视为 true）
 * @param remark    备注（可选）
 */
public record CheckinLuckBindingRequest(
        Long userId,
        Integer tierValue,
        String tierName,
        String tierColor,
        String tierDesc,
        String mode,
        String targetDate,
        Boolean enabled,
        String remark
) {
}
