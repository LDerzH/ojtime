package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 班级面板：保存某学生的个人覆盖（P4）。 */
@Data
public class TrainStudentOverrideRequest {
    /** 该生方向（空 = 继承班级方向；与班级相同则清除个人方向）。 */
    private TrainDirectionDTO direction;
    /** 该生完整有效方案（按 seq；后端与班级基础做 diff，只落「有差异」的覆盖行）。 */
    private List<NodeOverride> nodes = new ArrayList<>();

    @Data
    public static class NodeOverride {
        private Integer seq;
        private String title;
        private String target;
        private String unlock;
        /** true = 该生删掉此课次。 */
        private Boolean removed;
        private List<NodeProblem> problems = new ArrayList<>();
    }

    @Data
    public static class NodeProblem {
        private Long problemId;
        private Boolean required;
        private String target;
    }
}
