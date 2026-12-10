package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 更新节点：整体替换题目列表（换题/加题/删题/必做选做）。 */
@Data
public class TrainNodeUpdateRequest {
    private String title;
    private String target;
    private String unlock;
    private OffsetDateTime deadline;
    private List<NodeProblemItem> problems = new ArrayList<>();
    /** P4 口径修正：班级基础节点变更时是否让「已单独调整」的学生跟随（true=清除其覆盖改为跟随）；默认/空=false 保持不跟随。 */
    private Boolean applyToOverridden;

    @Data
    public static class NodeProblemItem {
        private Long problemId;
        private Boolean required;
        private String target;
    }
}
