package com.ojtime.web.stats.dto;

import com.ojtime.web.record.dto.RecordListItemVO;
import lombok.Data;

import java.util.List;

/**
 * 学生详情（GET /api/stats/student/{userId}）。
 */
@Data
public class StudentStatsVO {

    private Long userId;

    private String username;

    private String realname;

    /** 近期提交（最近 N 条，按时间倒序） */
    private List<RecordListItemVO> recent;

    /** 已 AC 题目（去重） */
    private List<ProblemBriefVO> solvedProblems;

    /** 卡点（同题 ≥2 次 WA 且未 AC） */
    private List<StuckVO> stuck;
}
