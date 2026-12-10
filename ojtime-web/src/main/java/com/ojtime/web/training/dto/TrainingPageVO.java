package com.ojtime.web.training.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 训练题单分页列表 VO。
 */
@Data
public class TrainingPageVO {

    private long total;

    private long page;

    private long size;

    private List<TrainingListItemVO> items = new ArrayList<>();
}
