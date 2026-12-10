package com.ojtime.web.solution.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 题解分页列表响应结构。
 */
@Data
public class SolutionPageVO {

    private long total;

    private long page;

    private long size;

    private List<SolutionListItemVO> items = new ArrayList<>();
}
