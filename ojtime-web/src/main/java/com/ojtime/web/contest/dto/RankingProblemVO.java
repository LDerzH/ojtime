package com.ojtime.web.contest.dto;

import lombok.Data;

/**
 * 榜单表头题目信息（对应比赛挂载的每题）。
 */
@Data
public class RankingProblemVO {

    private Long problemId;

    private String pid;

    private String title;

    /** 该题分值 */
    private Integer score;

    private Integer displayOrder;

    /**
     * 该题「第一个 AC（满分）」的人 userId；无人 AC 为 null。
     *
     * <p>前端用它把每题首位 AC 的格子染成浅绿（一血标识）。
     * 取值口径：赛内提交（已按比赛时间区间过滤）中，首个达到满分的提交者。</p>
     */
    private Long firstAcUserId;

    private Long studentFirstAcUserId;

    private Long teacherFirstAcUserId;
}
