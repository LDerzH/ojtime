package com.ojtime.web.aitask.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 造题任务分页（GET /api/ai-task）；items 按创建时间倒序。 */
@Data
public class AiMakerTaskPageVO {

    private long total;

    private long page;

    private long size;

    private List<AiMakerTaskVO> items = new ArrayList<>();
}
