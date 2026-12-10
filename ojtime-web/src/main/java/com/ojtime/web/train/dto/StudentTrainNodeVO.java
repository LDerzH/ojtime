package com.ojtime.web.train.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 学生端节点（含完成状态与解锁锁定态）。 */
@Data
public class StudentTrainNodeVO {
    private Long id;
    private Integer seq;
    private String title;
    private String target;
    private String unlock;
    /** completed | in_progress | not_started */
    private String status;
    private Boolean completed;
    /** 该生视角是否被锁（未解锁）。 */
    private Boolean locked;
    private String lockReason;
    private List<TrainNodeProblemVO> problems = new ArrayList<>();
}
