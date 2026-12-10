package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 方向：知识点标签 + 难度区间 + 说明 + （P4）自然语言意向 / AI 解析结果。 */
@Data
public class TrainDirectionDTO {
    private List<Long> tagIds = new ArrayList<>();
    private Integer difficultyMin;
    private Integer difficultyMax;
    private String description;
    /** P4：教师自然语言意向（意向驱动选题；可为空）。 */
    private String intent;
    /** P4：AI 对意向的解析结果（回显给教师确认；非请求字段）。 */
    private TrainIntentAnalysisVO analysis;
}
