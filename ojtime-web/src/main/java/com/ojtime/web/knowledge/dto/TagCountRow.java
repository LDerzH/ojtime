package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 知识点题目计数行（Mapper 聚合结果）。
 */
@Data
public class TagCountRow {

    private Long knowledgeTagId;

    private Long cnt;
}
