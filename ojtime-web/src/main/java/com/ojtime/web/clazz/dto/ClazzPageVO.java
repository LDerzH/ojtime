package com.ojtime.web.clazz.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 班级分页列表 VO。
 */
@Data
public class ClazzPageVO {

    private long total;

    private long page;

    private long size;

    private List<ClazzListItemVO> items = new ArrayList<>();
}
