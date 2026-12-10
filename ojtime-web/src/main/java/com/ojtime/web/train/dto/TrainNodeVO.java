package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 计划节点（第 seq 次课）。 */
@Data
public class TrainNodeVO {
    private Long id;
    private Integer seq;
    private String title;
    private String target;
    private String unlock;
    private String status;
    private OffsetDateTime deadline;
    private Boolean insufficient;
    private List<TrainNodeProblemVO> problems = new ArrayList<>();
}
