package com.ojtime.web.train.dto;

import lombok.Data;

/** 班级面板：一行一个学生（P4）。 */
@Data
public class TrainStudentSummaryVO {
    private Long studentId;
    private String username;
    private String realname;
    /** 该生是否已单独调整（存在个人覆盖）。 */
    private Boolean overridden;
    /** 该生覆盖涉及的课次数（含新增/修改/删除）。 */
    private Integer overrideNodeCount;
    /** 来源：class（班级成员）/ manual（手动分配）/ direct（单人计划）。 */
    private String source;
}
