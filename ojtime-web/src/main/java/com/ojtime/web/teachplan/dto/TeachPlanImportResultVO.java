package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 教学计划导入结果（dry-run 预览 / 落库，155 Slice1）。 */
@Data
public class TeachPlanImportResultVO {
    /** 是否为预览（true=未落库）。 */
    private Boolean dryRun;
    /** 是否已落库。 */
    private Boolean created;
    /** 目标计划 id（落库后 / 导入到已有计划）。 */
    private Long planId;
    private String planTitle;
    private Integer totalRows;
    private Integer validRows;
    private Integer errorRows;
    /** 逐行解析结果。 */
    private List<TeachPlanImportRowVO> stages = new ArrayList<>();
    /** 整体错误（文件级）。 */
    private List<String> errors = new ArrayList<>();
    /** 整体提示（标签未匹配等）。 */
    private List<String> warnings = new ArrayList<>();
}
