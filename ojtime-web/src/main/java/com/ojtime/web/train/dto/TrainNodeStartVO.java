package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 开始做题（解锁校验通过后返回本次课题目）。 */
@Data
public class TrainNodeStartVO {
    private Long nodeId;
    private Long planId;
    private Integer seq;
    private String title;
    private Boolean unlocked;
    private List<TrainNodeProblemVO> problems = new ArrayList<>();
    private String message;
}
