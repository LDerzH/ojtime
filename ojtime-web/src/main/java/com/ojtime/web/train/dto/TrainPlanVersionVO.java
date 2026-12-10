package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 计划版本快照（列表项）。 */
@Data
public class TrainPlanVersionVO {
    private Long id;
    private Integer version;
    private String reason;
    private Long todoId;
    private Long createdBy;
    private String createdByName;
    private OffsetDateTime createdAt;
    private Integer nodeCount;
    /** 该版本的课次 seq 列表。 */
    private List<Integer> seqs = new ArrayList<>();
}
