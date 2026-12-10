package com.ojtime.web.taglib.dto;

import lombok.Data;

/**
 * 标签下拉项 VO（供题库筛选 / 题目编辑 chip）。
 *
 * <p>{@code category} = {@code dimension}（向后兼容旧前端分组字段）。</p>
 */
@Data
public class TagOptionVO {

    private Long id;
    private String name;
    private String dimension;
    /** 同 dimension（兼容旧前端「分类」分组）。 */
    private String category;
    private String color;
    private Long parentId;
    private Integer level;
    private Boolean isLeaf;
    private String path;
}
