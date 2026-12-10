package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 教学计划阶段（155 Slice1）。 */
@Data
public class TeachPlanStageVO {
    private Long id;
    private Integer seq;
    private String title;
    private String objective;
    /** 知识点标签 id。 */
    private List<Long> tagIds = new ArrayList<>();
    /** 知识点标签名（回显）。 */
    private List<String> tagNames = new ArrayList<>();
    private Integer difficultyMin;
    private Integer difficultyMax;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    private String passRule;
}
