package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 节点内一道题（学生视角带 solved）。 */
@Data
public class TrainNodeProblemVO {
    private Long id;
    private Long problemId;
    private String pid;
    private String title;
    private Integer difficulty;
    private List<String> tags = new ArrayList<>();
    private Boolean required;
    private String target;
    private Integer sortOrder;
    /** 学生视角：该生是否已 AC（教师视角为 null）。 */
    private Boolean solved;
}
