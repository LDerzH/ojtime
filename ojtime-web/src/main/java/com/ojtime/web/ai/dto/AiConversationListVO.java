package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 会话列表分页（GET /api/ai/conversations）。 */
@Data
public class AiConversationListVO {

    private long total;

    private long page;

    private long size;

    private List<AiConversationVO> items = new ArrayList<>();
}
