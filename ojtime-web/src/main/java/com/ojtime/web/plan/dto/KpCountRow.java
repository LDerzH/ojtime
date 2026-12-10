package com.ojtime.web.plan.dto;

import lombok.Data;

/** 知识点维度聚合行（按知识点统计标注题数）。 */
@Data
public class KpCountRow {

    private Long kpId;
    private Long total;
    private Long basic;
    private Long adv;
}
