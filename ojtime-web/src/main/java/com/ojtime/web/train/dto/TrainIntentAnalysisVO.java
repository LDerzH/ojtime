package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 对教师自然语言意向的解析结果（P4，回显给教师确认）。 */
@Data
public class TrainIntentAnalysisVO {
    /** AI 解析出的知识点名称。 */
    private List<String> knowledgePoints = new ArrayList<>();
    /** 知识点名称映射到的本站标签 id（可能为空 = 站上无同名标签）。 */
    private List<Long> tagIds = new ArrayList<>();
    private Integer difficultyMin;
    private Integer difficultyMax;
    /** AI 给出的选题方向说明。 */
    private String summary;
}
