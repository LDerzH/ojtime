package com.ojtime.web.problem;

import lombok.Data;

/**
 * 列表页批量取标签的联查结果：题目 id + 标签信息。
 */
@Data
public class TagProblemJoin {

    private Long problemId;

    /** 标签 id */
    private Long id;

    private String name;

    private String color;

    /** 维度：knowledge / source / type / year。 */
    private String dimension;

    private Long parentId;

    private Boolean isLeaf;
}
