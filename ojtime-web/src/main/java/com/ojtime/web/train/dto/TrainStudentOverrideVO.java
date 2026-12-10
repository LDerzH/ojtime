package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 班级面板：某学生的有效方案（班级基础 ⊕ 个人覆盖 合并后；P4）。 */
@Data
public class TrainStudentOverrideVO {
    private Long planId;
    private Long studentId;
    private String username;
    private String realname;
    /** 该生是否已单独调整。 */
    private Boolean overridden;
    /** 生成模式（generate 时）：ai | rule | ai_failed。 */
    private String mode;
    /** 该生有效方向（个人覆盖优先，否则班级方向）。 */
    private TrainDirectionDTO direction;
    /** 该生有效方案（按 seq；节点 id：继承节点=基础节点 id，覆盖新增节点=负数合成 id）。 */
    private List<TrainNodeVO> nodes = new ArrayList<>();
    private List<String> suggestions = new ArrayList<>();
}
