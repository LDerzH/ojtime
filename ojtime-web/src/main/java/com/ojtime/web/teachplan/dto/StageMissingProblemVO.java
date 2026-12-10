package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 阶段达标判定中「某学生还差哪几题」（156 Slice2）。 */
@Data
public class StageMissingProblemVO {
    private Long problemId;
    private String pid;
    private String title;
}
