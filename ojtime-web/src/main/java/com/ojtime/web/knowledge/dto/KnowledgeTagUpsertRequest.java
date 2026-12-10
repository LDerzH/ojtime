package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 知识点新建 / 更新请求。
 */
@Data
public class KnowledgeTagUpsertRequest {

    /** 知识点名（必填）。 */
    private String name;
    /** 根节点稳定标识 code（可选；根节点建议填，子节点留空）。 */
    private String code;
    /** 展示色（可选）。 */
    private String color;
    /** 父节点 id（null = 根节点）。 */
    private Long parentId;
    /** 同层排序（可选，默认 0）。 */
    private Integer sort;
}
