package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.List;

/** 敏感词批量导入请求体。 */
@Data
public class SensitiveImportRequest {

    /** 词条列表（也可用 rawText 多行/逗号分隔） */
    private List<String> words;

    /** 原始文本（换行 / 逗号 / 分号分隔），与 words 合并 */
    private String rawText;

    /** 统一级别：1/2/3（默认 2） */
    private Integer level;

    /** 是否启用（默认 true） */
    private Boolean enabled;

    /** 备注 */
    private String remark;
}
