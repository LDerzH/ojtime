package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 历史消息分页（GET /api/ai/history）。 */
@Data
public class AiHistoryPageVO {

    private long total;

    private long page;

    private long size;

    private List<AiMessageVO> items = new ArrayList<>();
}
