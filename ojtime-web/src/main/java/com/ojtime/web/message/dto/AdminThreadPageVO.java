package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 管理端「全部会话」分页（GET /api/admin/pm/threads）。 */
@Data
public class AdminThreadPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminThreadVO> items = new ArrayList<>();
}
