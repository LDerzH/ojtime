package com.ojtime.web.problem.dto;

import lombok.Data;

/** 题目反向引用：比赛 / 作业项。 */
@Data
public class ProblemContestRefVO {
    private Long id;
    private String title;
}
