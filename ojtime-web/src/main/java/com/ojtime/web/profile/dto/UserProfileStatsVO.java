package com.ojtime.web.profile.dto;

import lombok.Data;

/**
 * 个人页统计卡（{@code GET /api/users/{id}/profile} 的 stats 字段）。
 *
 * <p>统计口径与 {@code /api/stats} 完全一致（复用同一套 SQL 思路）：</p>
 * <ul>
 *   <li>{@code acCount}：去重已 AC 且题目未软删的题数。</li>
 *   <li>{@code submitCount}：全部提交次数（含所有状态），题目未软删。</li>
 *   <li>{@code rate}：{@code acCount / submitCount}，保留两位小数（无提交为 0）。</li>
 *   <li>{@code acRank}：在全局 AC 榜的名次（1 起）；无 AC 记录未上榜则为 {@code null}。</li>
 * </ul>
 */
@Data
public class UserProfileStatsVO {

    /** 去重 AC 题目数 */
    private Integer acCount;

    /** 全部提交次数（所有状态） */
    private Integer submitCount;

    /** acCount / submitCount，两位小数 */
    private Double rate;

    /** AC 榜名次（1 起）；未上榜为 null */
    private Integer acRank;
}
