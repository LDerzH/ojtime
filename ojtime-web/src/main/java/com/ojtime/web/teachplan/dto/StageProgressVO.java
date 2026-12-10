package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 阶段进度总览 · 单个阶段（156 Slice2）。 */
@Data
public class StageProgressVO {
    private Integer seq;
    private String title;
    private String objective;
    /** pending | running | passed */
    private String status;
    /** 是否为班级当前阶段。 */
    private Boolean current;
    /** 该阶段对应的训练 plan id（未生成时为空）。 */
    private Long trainPlanId;
    private String trainPlanTitle;
    /** 阶段通过口径原始 JSON。 */
    private String passRule;
    private StagePassSummaryVO summary;
    private List<StageProgressStudentVO> students = new ArrayList<>();
}
