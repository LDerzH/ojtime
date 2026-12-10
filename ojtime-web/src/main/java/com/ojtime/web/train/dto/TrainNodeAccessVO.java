package com.ojtime.web.train.dto;

import lombok.Data;

/** 节点访问（解锁）状态。 */
@Data
public class TrainNodeAccessVO {
    private Long nodeId;
    private Long planId;
    private Integer seq;
    /** 是否被锁（学生视角；教师/管理员恒为 false）。 */
    private Boolean locked;
    /** 锁原因（locked=true 时给）。 */
    private String reason;
    /** 该生完成状态：completed | in_progress | not_started。 */
    private String status;
    private Boolean completed;
}
