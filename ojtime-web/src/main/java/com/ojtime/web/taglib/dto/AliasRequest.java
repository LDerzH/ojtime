package com.ojtime.web.taglib.dto;

import lombok.Data;

/** 别名新增请求（别名全局唯一、不区分大小写、不与任何标签名重复）。 */
@Data
public class AliasRequest {

    /** 别名文本。 */
    private String alias;

    /** 兼容字段：未传 {@link #alias} 时取 {@code value}。 */
    private String value;

    public String resolve() {
        if (alias != null && !alias.isBlank()) {
            return alias;
        }
        return value;
    }
}
