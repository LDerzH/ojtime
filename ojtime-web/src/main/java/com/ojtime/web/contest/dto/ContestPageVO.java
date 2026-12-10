package com.ojtime.web.contest.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 比赛/作业分页列表 VO。
 */
@Data
public class ContestPageVO {

    private long total;

    private long page;

    private long size;

    private List<ContestListItemVO> items = new ArrayList<>();
}
