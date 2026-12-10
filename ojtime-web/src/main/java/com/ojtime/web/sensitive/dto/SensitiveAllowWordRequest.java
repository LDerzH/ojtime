package com.ojtime.web.sensitive.dto;

import lombok.Data;

/** 豁免词新增请求体。 */
@Data
public class SensitiveAllowWordRequest {

    /** 豁免词（必填，≤255） */
    private String word;

    /** 备注 */
    private String remark;
}
