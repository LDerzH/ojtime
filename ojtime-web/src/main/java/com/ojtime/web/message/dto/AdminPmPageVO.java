package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 管理端私信分页（GET /api/admin/pm/with、/recycle）；with 按时间降序（最新在前）。 */
@Data
public class AdminPmPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminPmMessageVO> items = new ArrayList<>();
}
