package com.ojtime.web.taglib.dto;

import lombok.Data;

/** 标签别名行（表 {@code tag_alias}；用于批量构建「别名 → 标签 id」索引）。 */
@Data
public class TagAliasRow {
    private String alias;
    private Long tagId;
}
