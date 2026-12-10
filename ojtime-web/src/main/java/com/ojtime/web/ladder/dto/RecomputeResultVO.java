package com.ojtime.web.ladder.dto;

import lombok.Data;

/**
 * 天梯重算结果。
 */
@Data
public class RecomputeResultVO {

    /** 扫描到的候选比赛数（已结束、计入天梯）。 */
    private int candidateContests;

    /** 实际产生积分变化的比赛数。 */
    private int appliedContests;

    /** 跳过（人数不足等）的比赛数。 */
    private int skippedContests;

    /** 写入的涨跌明细条数。 */
    private int changeRows;

    /** 当前上榜人数。 */
    private int ratedUsers;

    /** 完成时间（ISO 字符串）。 */
    private String generatedAt;
}
