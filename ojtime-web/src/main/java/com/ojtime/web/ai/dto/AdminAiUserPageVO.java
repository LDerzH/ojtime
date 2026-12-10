package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 管理端 · AI 使用用户分页（GET /api/admin/ai/users）。 */
@Data
public class AdminAiUserPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminAiUserVO> items = new ArrayList<>();
}
