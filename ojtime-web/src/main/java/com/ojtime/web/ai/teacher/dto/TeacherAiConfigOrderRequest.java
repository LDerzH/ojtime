package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

import java.util.List;

/** 调整个人 AI 配置顺序：按 ids 的顺序排列（未列出的排在后面）。 */
@Data
public class TeacherAiConfigOrderRequest {
    private List<Long> ids;
}
