package com.ojtime.web.plan.dto;

import lombok.Data;

/** 单题标注请求。 */
@Data
public class ProblemKpUpsertRequest {

    private Long kpId;

    /** basic / adv。 */
    private String level;
}
