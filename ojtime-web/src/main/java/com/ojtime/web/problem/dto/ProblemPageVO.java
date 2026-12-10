package com.ojtime.web.problem.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 题目分页列表响应结构。
 */
@Data
public class ProblemPageVO {

    private long total;

    private long page;

    private long size;

    private List<ProblemListItemVO> items = new ArrayList<>();
}
