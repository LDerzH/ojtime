package com.ojtime.web.knowledge.dto;

import lombok.Data;

import java.util.List;

/**
 * 知识点树节点 VO（树形返回，children 递归）。
 */
@Data
public class KnowledgeTagVO {

    private Long id;
    private String name;
    /** 根节点稳定标识（category 代码），非根为 null。 */
    private String code;
    private String color;
    private Long parentId;
    private Integer sort;
    /** category / tag / manual。 */
    private String source;
    /** 迁移来源 problem_tag.id（人工新建为 null）。 */
    private Long sourceTagId;
    /** 关联的在用题数（仅查询时可填，默认 0）。 */
    private Long problemCount;
    /** 子节点（根节点才有；叶子为空列表）。 */
    private List<KnowledgeTagVO> children;
}
