package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 整体保存阶段列表请求（155 Slice1）。 */
@Data
public class TeachPlanSaveStagesRequest {
    /** 按期望顺序提交的阶段列表（含新增 / 修改 / 保留；未出现的已有阶段将被删除）。 */
    private List<TeachPlanStageItemDTO> stages = new ArrayList<>();
}
