package com.ojtime.web.plan.dto;

import lombok.Data;

/** 通用「kp_id → 引用行数」聚合行（student_kp / class_kp_taught 等）。 */
@Data
public class KpRefCountRow {

    private Long kpId;
    private Long cnt;
}
