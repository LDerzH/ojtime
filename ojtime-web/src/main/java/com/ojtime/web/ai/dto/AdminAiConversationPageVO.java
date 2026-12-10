package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 管理端 · 某用户会话分页（GET /api/admin/ai/users/{userId}/conversations）。 */
@Data
public class AdminAiConversationPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminAiConversationVO> items = new ArrayList<>();
}
