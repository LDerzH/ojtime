package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 学生端生效计划（含进度汇总）。 */
@Data
public class StudentTrainPlanVO {
    private Long id;
    private String title;
    private String scope;
    private Long clazzId;
    private String clazzName;
    private Integer version;
    private Integer totalLessons;
    private Integer completedLessons;
    /** 当前课次（第一个未完成课次的 seq；全部完成则为 totalLessons+1）。 */
    private Integer currentSeq;
    private List<StudentTrainNodeVO> nodes = new ArrayList<>();
}
