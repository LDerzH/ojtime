package com.ojtime.web.plan.dto;

import lombok.Data;

/** 按难度批量重算标档请求。 */
@Data
public class DifficultyConvertRequest {

    /** 阈值：difficulty ≤ threshold → basic，否则 adv；null 时读 plan.convert.adv-min-difficulty。 */
    private Integer threshold;

    /** 只预览不写库（默认 true）。 */
    private Boolean dryRun = Boolean.TRUE;
}
