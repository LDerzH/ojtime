package com.ojtime.web.contest.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 「我的提交状态」聚合 VO（阶段180）。
 *
 * <p>{@code GET /api/contests/{id}/my-submissions} 的响应：当前用户在本比赛
 * 每题的代表提交 + 比赛赛制 + 是否已结束。</p>
 */
@Data
public class ContestMySubmissionsVO {

    /** 赛制：ACM / OI / IOI / LEDO */
    private String rule;

    /** 比赛是否已结束（now >= endAt，后端判定） */
    private Boolean ended;

    /** 每题代表提交（与题目列表一一对齐，按 displayOrder 顺序） */
    private List<ContestMySubmissionVO> items = new ArrayList<>();
}
