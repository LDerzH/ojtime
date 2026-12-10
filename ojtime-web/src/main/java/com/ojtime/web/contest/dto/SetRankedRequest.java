package com.ojtime.web.contest.dto;

import lombok.Data;

/**
 * 设置参赛人「是否计入榜单」请求体（阶段183）。
 *
 * <p>POST /api/contests/{id}/participants/{uid}/ranked，body {@code {"ranked": true|false}}。</p>
 */
@Data
public class SetRankedRequest {

    /** true=计入榜单；false=不计入榜单（仍可提交） */
    private Boolean ranked;
}
