package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 多班对比 · 一份教学计划被多个班级挂载时的横向对比（157 Slice3）。 */
@Data
public class ClazzPlanComparisonVO {
    private Long teachPlanId;
    private String teachPlanTitle;
    private String teachPlanTerm;
    private Integer stageCount;
    /** 挂载该计划的班级数。 */
    private Integer clazzCount;
    /** 阶段标题（表头列，按 seq 升序）。 */
    private List<StageHeader> stages = new ArrayList<>();
    /** 各班一行。 */
    private List<ClazzComparisonRowVO> classes = new ArrayList<>();

    /** 阶段表头（seq + title）。 */
    @Data
    public static class StageHeader {
        private Integer seq;
        private String title;

        public StageHeader() {
        }

        public StageHeader(Integer seq, String title) {
            this.seq = seq;
            this.title = title;
        }
    }
}
