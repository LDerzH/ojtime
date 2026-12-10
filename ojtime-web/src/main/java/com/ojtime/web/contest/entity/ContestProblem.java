package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 比赛/作业 挂载的题目（题号 + 分值 + 顺序）。字段与 03-数据库设计.sql 一致。
 */
@Data
@TableName("contest_problem")
public class ContestProblem {

    private Long contestId;

    private Long problemId;

    /** 展示顺序，从 0/1 递增 */
    private Integer displayOrder;

    /** 该题在本比赛中的分值 */
    private Integer score;
}
