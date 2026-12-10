package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 班级已讲授知识点查询行（class_kp_taught join kp / users 的只读投影）。 */
@Data
public class TaughtKpRow {

    private Long id;

    private Long classId;

    private Long kpId;

    private OffsetDateTime taughtAt;

    private Long operatorId;

    private String kpName;

    private Integer sortOrder;

    private String operatorUsername;

    private String operatorRealname;
}
