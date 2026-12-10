package com.ojtime.web.training.dto;

import lombok.Data;

import java.util.List;

/**
 * 更新训练题单请求体。字段可选，仅更新传入的非 null 字段。
 */
@Data
public class TrainingUpdateRequest {

    private String title;

    private String description;

    /** 可见范围：public / clazz / private。为空时按 isPublic/clazzId 兼容推导 */
    private String visibility;

    private Boolean isPublic;

    private Long clazzId;

    /** 若传入则全量覆盖题目列表（格式同创建） */
    private List<TrainingCreateRequest.ProblemItem> problems;
}
