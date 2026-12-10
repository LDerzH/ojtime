package com.ojtime.web.taglib.dto;

import lombok.Data;

/** 挂在某标签下的题目行。 */
@Data
public class TaggedProblemVO {

    private Long id;
    private String pid;
    private String title;
    private Integer difficulty;
    private Boolean deleted;
}
