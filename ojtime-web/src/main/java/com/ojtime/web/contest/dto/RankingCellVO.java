package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 榜单某用户在单题上的表现（ACM 与 OI 字段复用）。
 */
@Data
public class RankingCellVO {

    private Long problemId;

    /** 该题分值 */
    private Integer score;

    /** 是否 AC / 满分 */
    private Boolean solved;

    /** 提交次数（到首次 AC 为止的提交数，含 AC 那次；未 AC 则为全部提交数） */
    private Integer attempts;

    /** 首次 AC 距比赛开始的分钟数（ACM 罚时分子；未 AC 为 null） */
    private Integer solvedMinutes;

    /** 首次 AC 前的错误次数（ACM 罚时，每次 +20 分钟；未 AC 为 null） */
    private Integer wrongCount;

    /** OI 制：该题所得分（= 比赛内该题分值 × 最高得分率；按测试点给分后 得分率 = record.score / 题目总分） */
    private Integer earnedScore;

    /** 该题当前展示状态：AC / WA / TLE / ... / null（未提交） */
    private String status;

    /** 最后一次提交的记录 id（点开可看代码）；无提交为 null */
    private Long lastSubmitId;

    /** 最后一次提交时间（列表格子小字用） */
    private OffsetDateTime lastSubmitAt;

    /** 最后一次 AC 的记录 id（已 AC 时点开看这份代码）；未 AC 为 null */
    private Long lastAcId;

    /** 最后一次提交距开赛的分钟数（非 AC 格小字用；无提交为 null） */
    private Integer lastSubmitMinutes;

    /** 最后一次 AC 距开赛的分钟数（AC 格小字用；未 AC 为 null） */
    private Integer lastAcMinutes;

    /** 赛后补交最终得分（按比赛分值折算后）。null 表示赛后无提交或赛后分不高于赛内。仅 OI/IOI/LEDO 赛制生效。 */
    private Integer afterContestScore;

    /**
     * 赛后补交中最优的那条记录 id（点开可看代码）。
     * 用于「赛内无提交、只有赛后补交」的格子：这种格子没有 lastSubmitId，
     * 但前端也应允许点开查看对应提交记录。无赛后补交为 null。
     */
    private Long afterContestRecordId;
}
