package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 数据质量门禁项（看板用）。
 */
@Data
public class QualityGateVO {

    /** 门禁标识（如 knowledge.coverage）。 */
    private String key;
    /** 中文名。 */
    private String label;
    /** 指标口径描述。 */
    private String metric;
    /** 实际值（比率用 0–1；计数用整数）。 */
    private double actual;
    /** 阈值。 */
    private double threshold;
    /** 是否达标。 */
    private boolean pass;
    /** 是否为 P1 硬门禁（不达标则禁用对应自动化入口）。 */
    private boolean blocking;
    /** 备注（如「覆盖率 < 90% 时自动选题入口不可用」）。 */
    private String note;
}
