package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 学生名册分页 VO（阶段25）。
 */
@Data
public class AdminUserPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminUserVO> items = new ArrayList<>();
}
