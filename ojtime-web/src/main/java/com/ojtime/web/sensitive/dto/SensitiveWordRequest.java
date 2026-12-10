package com.ojtime.web.sensitive.dto;

import lombok.Data;

/** 敏感词新增 / 编辑请求体。 */
@Data
public class SensitiveWordRequest {

    /** 词条（必填，≤255） */
    private String word;

    /** 级别：1=提示 2=拦截（默认）3=硬拦；缺省按 2 */
    private Integer level;

    /** 是否启用；缺省 true */
    private Boolean enabled;

    /** 分类（可空） */
    private String category;

    /** 备注（可空，≤255） */
    private String remark;
}
