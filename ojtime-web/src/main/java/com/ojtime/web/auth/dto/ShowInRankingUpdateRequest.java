package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 修改「排行榜显示我」开关请求体（阶段206 · PUT /api/auth/show-in-ranking）。
 *
 * <p>仅教师/管理员（持身份权限点）可设置；学生调用会被拒绝（403）。</p>
 */
@Data
public class ShowInRankingUpdateRequest {

    /** true=在排行榜中显示我；false=不在排行榜中显示（默认） */
    private Boolean showInRanking;
}
