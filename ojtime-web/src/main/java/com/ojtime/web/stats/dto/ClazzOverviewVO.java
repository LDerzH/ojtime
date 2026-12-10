package com.ojtime.web.stats.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级概览行（GET /api/stats/clazz/{id}/overview）。
 *
 * <p>统计口径：</p>
 * <ul>
 *   <li>{@code acCount}：去重 AC 的题目数（该学生在这些题上至少有一次 AC）。</li>
 *   <li>{@code submitCount}：全部提交次数（含所有状态：AC/WA/TLE/…/WAITING）。</li>
 *   <li>{@code rate}：{@code acCount / submitCount}，保留两位小数（无提交为 0）。</li>
 *   <li>{@code weekAc}：近 7 天内「首次 AC」的题目数（按该题最早一次 AC 的提交时间是否落在近 7 天内计）。</li>
 *   <li>{@code lastSubmitAt}：最近一次提交时间（无提交为 null）。</li>
 * </ul>
 */
@Data
public class ClazzOverviewVO {

    private Long userId;

    private String username;

    private String realname;

    /** 去重 AC 题目数 */
    private Integer acCount;

    /** 全部提交次数（所有状态） */
    private Integer submitCount;

    /** acCount / submitCount，两位小数 */
    private Double rate;

    /** 近 7 天首次 AC 题数 */
    private Integer weekAc;

    /** 最近一次提交时间 */
    private OffsetDateTime lastSubmitAt;
}
