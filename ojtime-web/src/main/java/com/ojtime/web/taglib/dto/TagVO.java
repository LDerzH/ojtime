package com.ojtime.web.taglib.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 标签树节点 VO（children 递归）。 */
@Data
public class TagVO {

    private Long id;
    private String name;
    private String dimension;
    private Long parentId;
    private Integer level;
    private Boolean isLeaf;
    private Integer sortOrder;
    private String path;
    /** 关联的在用题数（仅查询时填）。 */
    private Long problemCount;
    /** 别名（可选返回）。 */
    private List<String> aliases;
    private List<TagVO> children = new ArrayList<>();
}
