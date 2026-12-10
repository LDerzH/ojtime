package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 某阶段导入解析结果（155 Slice1）。 */
@Data
public class TeachPlanImportRowVO {
    /** 物理行号（1 起）。 */
    private Integer line;
    private Integer seq;
    private String title;
    private String objective;
    /** 原始知识点名列表。 */
    private List<String> tagNames = new ArrayList<>();
    /** 匹配到的标签 id。 */
    private List<Long> tagIds = new ArrayList<>();
    /** 匹配不到的标签名（提示，不阻断）。 */
    private List<String> tagUnmatched = new ArrayList<>();
    private Integer difficultyMin;
    private Integer difficultyMax;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    /** 该行校验错误（非空即不合法）。 */
    private String error;
    /** 提示（非阻断）。 */
    private String warning;
}
