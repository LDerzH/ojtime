package com.ojtime.web.audit.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 可选动作项（阶段57，供前端筛选下拉）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditActionVO {

    /** 动作标识。 */
    private String value;

    /** 中文名。 */
    private String label;
}
